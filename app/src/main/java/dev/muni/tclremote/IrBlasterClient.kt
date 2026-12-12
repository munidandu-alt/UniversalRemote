package dev.muni.tclremote

import android.content.Context
import android.hardware.ConsumerIrManager

/**
 * Infrared (IR) blaster driver using Android's ConsumerIrManager.
 * Generates accurate NEC (38 kHz), Samsung32 (38 kHz), Sony SIRC 12-bit (40 kHz), and RC5 (36 kHz)
 * pulse trains for major TV brands on phones equipped with an IR emitter.
 */
class IrBlasterClient(
    context: Context,
    private val irProfileId: String,
    private val listener: TvClientListener,
) : TvClient {
    override val protocol: TvProtocol = TvProtocol.IR_BLASTER
    private val ir = context.applicationContext.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
    private val profile = IrDatabase.profileFor(irProfileId)
    @Volatile override var ready: Boolean = false
        private set

    fun hasHardwareIr(): Boolean = try {
        ir?.hasIrEmitter() == true
    } catch (_: Exception) {
        false
    }

    override fun start() {
        if (hasHardwareIr()) {
            ready = true
            listener.onReady(this)
        } else {
            ready = false
            listener.onStatus(this, "No IR blaster on this phone · Switch to a Wi-Fi TV")
        }
    }

    override fun sendKey(key: RemoteKey) {
        val mgr = ir ?: return
        if (!ready) return
        val cmd = profile.commands[key] ?: return
        val (freq, pattern) = when (profile.encoding) {
            IrEncoding.NEC -> 38_000 to encodeNec(profile.address, cmd)
            IrEncoding.SAMSUNG32 -> 38_000 to encodeSamsung32(profile.address, cmd)
            IrEncoding.SONY12 -> 40_000 to encodeSony12(profile.address, cmd)
            IrEncoding.RC5 -> 36_000 to encodeRc5(profile.address, cmd)
        }
        try {
            mgr.transmit(freq, pattern)
        } catch (_: Exception) {
        }
    }

    override fun launchApp(app: AppShortcut) {
        sendKey(RemoteKey.HOME)
    }

    override fun sendText(text: String) {
        // IR remotes do not support raw string injection.
    }

    override fun close() {
        ready = false
    }

    private fun encodeNec(address: Int, command: Int): IntArray {
        val out = ArrayList<Int>(68)
        out.add(9000); out.add(4500)
        val addrLo = address and 0xFF
        val addrHi = if (address > 0xFF) (address ushr 8) and 0xFF else (addrLo.inv() and 0xFF)
        val cmdLo = command and 0xFF
        val cmdInv = cmdLo.inv() and 0xFF
        val bits = listOf(addrLo, addrHi, cmdLo, cmdInv)
        for (byteVal in bits) {
            for (bit in 0 until 8) {
                out.add(560)
                out.add(if (((byteVal ushr bit) and 1) == 1) 1690 else 560)
            }
        }
        out.add(560)
        out.add(40_000)
        return out.toIntArray()
    }

    private fun encodeSamsung32(address: Int, command: Int): IntArray {
        val out = ArrayList<Int>(68)
        out.add(4500); out.add(4500)
        val addr = address and 0xFF
        val cmd = command and 0xFF
        val cmdInv = cmd.inv() and 0xFF
        val bytes = listOf(addr, addr, cmd, cmdInv)
        for (b in bytes) {
            for (bit in 0 until 8) {
                out.add(560)
                out.add(if (((b ushr bit) and 1) == 1) 1690 else 560)
            }
        }
        out.add(560)
        out.add(40_000)
        return out.toIntArray()
    }

    private fun encodeSony12(address: Int, command: Int): IntArray {
        val out = ArrayList<Int>(80)
        // Sony SIRC frames are repeated 3 times for reliability.
        repeat(3) {
            out.add(2400); out.add(600)
            for (bit in 0 until 7) {
                out.add(if (((command ushr bit) and 1) == 1) 1200 else 600)
                out.add(600)
            }
            for (bit in 0 until 5) {
                out.add(if (((address ushr bit) and 1) == 1) 1200 else 600)
                out.add(600)
            }
            out.add(20_000)
        }
        return out.toIntArray()
    }

    private var rc5Toggle = 0
    private fun encodeRc5(address: Int, command: Int): IntArray {
        rc5Toggle = rc5Toggle xor 1
        val frame = (1 shl 13) or (1 shl 12) or (rc5Toggle shl 11) or ((address and 0x1F) shl 6) or (command and 0x3F)
        val raw = ArrayList<Pair<Boolean, Int>>(28)
        for (i in 13 downTo 0) {
            val bit = (frame ushr i) and 1
            if (bit == 1) {
                raw.add(false to 889); raw.add(true to 889)
            } else {
                raw.add(true to 889); raw.add(false to 889)
            }
        }
        // Merge adjacent same-state pulses; ConsumerIrManager expects mark-first alternating durations.
        val merged = ArrayList<Int>()
        var idx = 0
        while (idx < raw.size && !raw[idx].first) idx++
        while (idx < raw.size) {
            val state = raw[idx].first
            var dur = 0
            while (idx < raw.size && raw[idx].first == state) {
                dur += raw[idx].second
                idx++
            }
            merged.add(dur)
        }
        if (merged.size % 2 == 1) merged.add(889)
        return merged.toIntArray()
    }
}

enum class IrEncoding { NEC, SAMSUNG32, SONY12, RC5 }

data class IrBrandProfile(
    val id: String,
    val label: String,
    val encoding: IrEncoding,
    val address: Int,
    val commands: Map<RemoteKey, Int>,
)

object IrDatabase {
    private val samsung = IrBrandProfile(
        id = "samsung_ir",
        label = "Samsung TV (IR)",
        encoding = IrEncoding.SAMSUNG32,
        address = 0x07,
        commands = mapOf(
            RemoteKey.POWER to 0x02, RemoteKey.INPUT to 0x01, RemoteKey.SETTINGS to 0x1A,
            RemoteKey.SEARCH to 0x79, RemoteKey.UP to 0x60, RemoteKey.DOWN to 0x61,
            RemoteKey.LEFT to 0x65, RemoteKey.RIGHT to 0x62, RemoteKey.OK to 0x68,
            RemoteKey.BACK to 0x58, RemoteKey.HOME to 0x79, RemoteKey.MENU to 0x1A,
            RemoteKey.GUIDE to 0x4F, RemoteKey.INFO to 0x1F,
            RemoteKey.VOL_UP to 0x07, RemoteKey.VOL_DOWN to 0x0B, RemoteKey.MUTE to 0x0F,
            RemoteKey.CH_UP to 0x12, RemoteKey.CH_DOWN to 0x10,
            RemoteKey.REW to 0x45, RemoteKey.PLAY_PAUSE to 0x47, RemoteKey.FF to 0x48,
            RemoteKey.PREV to 0x45, RemoteKey.NEXT to 0x48,
            RemoteKey.NUM_0 to 0x11, RemoteKey.NUM_1 to 0x04, RemoteKey.NUM_2 to 0x05,
            RemoteKey.NUM_3 to 0x06, RemoteKey.NUM_4 to 0x08, RemoteKey.NUM_5 to 0x09,
            RemoteKey.NUM_6 to 0x0A, RemoteKey.NUM_7 to 0x0C, RemoteKey.NUM_8 to 0x0D,
            RemoteKey.NUM_9 to 0x0E,
            RemoteKey.RED to 0x6C, RemoteKey.GREEN to 0x14, RemoteKey.YELLOW to 0x15, RemoteKey.BLUE to 0x16,
        )
    )

    private val lg = IrBrandProfile(
        id = "lg_ir",
        label = "LG TV (IR)",
        encoding = IrEncoding.NEC,
        address = 0x04,
        commands = mapOf(
            RemoteKey.POWER to 0x08, RemoteKey.INPUT to 0x0B, RemoteKey.SETTINGS to 0x43,
            RemoteKey.SEARCH to 0x7C, RemoteKey.UP to 0x40, RemoteKey.DOWN to 0x41,
            RemoteKey.LEFT to 0x07, RemoteKey.RIGHT to 0x06, RemoteKey.OK to 0x44,
            RemoteKey.BACK to 0x28, RemoteKey.HOME to 0x7C, RemoteKey.MENU to 0x43,
            RemoteKey.GUIDE to 0xAB, RemoteKey.INFO to 0xAA,
            RemoteKey.VOL_UP to 0x02, RemoteKey.VOL_DOWN to 0x03, RemoteKey.MUTE to 0x09,
            RemoteKey.CH_UP to 0x00, RemoteKey.CH_DOWN to 0x01,
            RemoteKey.REW to 0x8F, RemoteKey.PLAY_PAUSE to 0xB0, RemoteKey.FF to 0x8E,
            RemoteKey.PREV to 0x8F, RemoteKey.NEXT to 0x8E,
            RemoteKey.NUM_0 to 0x10, RemoteKey.NUM_1 to 0x11, RemoteKey.NUM_2 to 0x12,
            RemoteKey.NUM_3 to 0x13, RemoteKey.NUM_4 to 0x14, RemoteKey.NUM_5 to 0x15,
            RemoteKey.NUM_6 to 0x16, RemoteKey.NUM_7 to 0x17, RemoteKey.NUM_8 to 0x18,
            RemoteKey.NUM_9 to 0x19,
            RemoteKey.RED to 0x72, RemoteKey.GREEN to 0x71, RemoteKey.YELLOW to 0x63, RemoteKey.BLUE to 0x61,
        )
    )

    private val sony = IrBrandProfile(
        id = "sony_ir",
        label = "Sony TV (IR)",
        encoding = IrEncoding.SONY12,
        address = 0x01,
        commands = mapOf(
            RemoteKey.POWER to 0x15, RemoteKey.INPUT to 0x25, RemoteKey.SETTINGS to 0x60,
            RemoteKey.UP to 0x74, RemoteKey.DOWN to 0x75, RemoteKey.LEFT to 0x34,
            RemoteKey.RIGHT to 0x33, RemoteKey.OK to 0x65, RemoteKey.BACK to 0x62,
            RemoteKey.HOME to 0x60, RemoteKey.MENU to 0x60, RemoteKey.INFO to 0x3A,
            RemoteKey.VOL_UP to 0x12, RemoteKey.VOL_DOWN to 0x13, RemoteKey.MUTE to 0x14,
            RemoteKey.CH_UP to 0x10, RemoteKey.CH_DOWN to 0x11,
            RemoteKey.NUM_0 to 0x09, RemoteKey.NUM_1 to 0x00, RemoteKey.NUM_2 to 0x01,
            RemoteKey.NUM_3 to 0x02, RemoteKey.NUM_4 to 0x03, RemoteKey.NUM_5 to 0x04,
            RemoteKey.NUM_6 to 0x05, RemoteKey.NUM_7 to 0x06, RemoteKey.NUM_8 to 0x07,
            RemoteKey.NUM_9 to 0x08,
        )
    )

    private val tcl = IrBrandProfile(
        id = "tcl_ir",
        label = "TCL / Roku TV (IR)",
        encoding = IrEncoding.NEC,
        address = 0xC7EA,
        commands = mapOf(
            RemoteKey.POWER to 0x17, RemoteKey.INPUT to 0x0F, RemoteKey.SETTINGS to 0x61,
            RemoteKey.UP to 0x19, RemoteKey.DOWN to 0x33, RemoteKey.LEFT to 0x1E,
            RemoteKey.RIGHT to 0x2D, RemoteKey.OK to 0x2A, RemoteKey.BACK to 0x66,
            RemoteKey.HOME to 0x03, RemoteKey.MENU to 0x61, RemoteKey.INFO to 0x61,
            RemoteKey.VOL_UP to 0x0F, RemoteKey.VOL_DOWN to 0x10, RemoteKey.MUTE to 0x20,
            RemoteKey.CH_UP to 0x19, RemoteKey.CH_DOWN to 0x33,
            RemoteKey.REW to 0x0D, RemoteKey.PLAY_PAUSE to 0x4C, RemoteKey.FF to 0x2C,
        )
    )

    private val hisense = IrBrandProfile(
        id = "hisense_ir",
        label = "Hisense TV (IR)",
        encoding = IrEncoding.NEC,
        address = 0xBF00,
        commands = mapOf(
            RemoteKey.POWER to 0x0D, RemoteKey.INPUT to 0x12, RemoteKey.SETTINGS to 0x14,
            RemoteKey.UP to 0x16, RemoteKey.DOWN to 0x17, RemoteKey.LEFT to 0x19,
            RemoteKey.RIGHT to 0x18, RemoteKey.OK to 0x15, RemoteKey.BACK to 0x48,
            RemoteKey.HOME to 0x52, RemoteKey.MENU to 0x14, RemoteKey.INFO to 0x0E,
            RemoteKey.VOL_UP to 0x44, RemoteKey.VOL_DOWN to 0x43, RemoteKey.MUTE to 0x0E,
            RemoteKey.CH_UP to 0x4A, RemoteKey.CH_DOWN to 0x4B,
            RemoteKey.NUM_0 to 0x00, RemoteKey.NUM_1 to 0x01, RemoteKey.NUM_2 to 0x02,
            RemoteKey.NUM_3 to 0x03, RemoteKey.NUM_4 to 0x04, RemoteKey.NUM_5 to 0x05,
            RemoteKey.NUM_6 to 0x06, RemoteKey.NUM_7 to 0x07, RemoteKey.NUM_8 to 0x08,
            RemoteKey.NUM_9 to 0x09,
        )
    )

    private val vizio = IrBrandProfile(
        id = "vizio_ir",
        label = "Vizio TV (IR)",
        encoding = IrEncoding.NEC,
        address = 0x04,
        commands = mapOf(
            RemoteKey.POWER to 0x08, RemoteKey.INPUT to 0x2F, RemoteKey.SETTINGS to 0x43,
            RemoteKey.UP to 0x45, RemoteKey.DOWN to 0x46, RemoteKey.LEFT to 0x47,
            RemoteKey.RIGHT to 0x48, RemoteKey.OK to 0x44, RemoteKey.BACK to 0x28,
            RemoteKey.HOME to 0x42, RemoteKey.MENU to 0x43, RemoteKey.INFO to 0x27,
            RemoteKey.VOL_UP to 0x02, RemoteKey.VOL_DOWN to 0x03, RemoteKey.MUTE to 0x09,
            RemoteKey.CH_UP to 0x00, RemoteKey.CH_DOWN to 0x01,
            RemoteKey.NUM_0 to 0x10, RemoteKey.NUM_1 to 0x11, RemoteKey.NUM_2 to 0x12,
            RemoteKey.NUM_3 to 0x13, RemoteKey.NUM_4 to 0x14, RemoteKey.NUM_5 to 0x15,
            RemoteKey.NUM_6 to 0x16, RemoteKey.NUM_7 to 0x17, RemoteKey.NUM_8 to 0x18,
            RemoteKey.NUM_9 to 0x19,
        )
    )

    private val philips = IrBrandProfile(
        id = "philips_ir",
        label = "Philips TV (IR)",
        encoding = IrEncoding.RC5,
        address = 0x00,
        commands = mapOf(
            RemoteKey.POWER to 0x0C, RemoteKey.INPUT to 0x38, RemoteKey.SETTINGS to 0x3B,
            RemoteKey.UP to 0x10, RemoteKey.DOWN to 0x11, RemoteKey.LEFT to 0x15,
            RemoteKey.RIGHT to 0x16, RemoteKey.OK to 0x17, RemoteKey.BACK to 0x0A,
            RemoteKey.HOME to 0x3B, RemoteKey.MENU to 0x3B, RemoteKey.INFO to 0x0F,
            RemoteKey.VOL_UP to 0x10, RemoteKey.VOL_DOWN to 0x11, RemoteKey.MUTE to 0x0D,
            RemoteKey.CH_UP to 0x20, RemoteKey.CH_DOWN to 0x21,
            RemoteKey.NUM_0 to 0x00, RemoteKey.NUM_1 to 0x01, RemoteKey.NUM_2 to 0x02,
            RemoteKey.NUM_3 to 0x03, RemoteKey.NUM_4 to 0x04, RemoteKey.NUM_5 to 0x05,
            RemoteKey.NUM_6 to 0x06, RemoteKey.NUM_7 to 0x07, RemoteKey.NUM_8 to 0x08,
            RemoteKey.NUM_9 to 0x09,
        )
    )

    private val toshiba = IrBrandProfile(
        id = "toshiba_ir",
        label = "Toshiba / Insignia TV (IR)",
        encoding = IrEncoding.NEC,
        address = 0x40,
        commands = mapOf(
            RemoteKey.POWER to 0x12, RemoteKey.INPUT to 0x0F, RemoteKey.SETTINGS to 0x5B,
            RemoteKey.UP to 0x19, RemoteKey.DOWN to 0x1D, RemoteKey.LEFT to 0x42,
            RemoteKey.RIGHT to 0x40, RemoteKey.OK to 0x21, RemoteKey.BACK to 0x22,
            RemoteKey.HOME to 0x5B, RemoteKey.MENU to 0x5B, RemoteKey.INFO to 0x16,
            RemoteKey.VOL_UP to 0x1A, RemoteKey.VOL_DOWN to 0x1E, RemoteKey.MUTE to 0x10,
            RemoteKey.CH_UP to 0x1B, RemoteKey.CH_DOWN to 0x1F,
            RemoteKey.NUM_0 to 0x00, RemoteKey.NUM_1 to 0x01, RemoteKey.NUM_2 to 0x02,
            RemoteKey.NUM_3 to 0x03, RemoteKey.NUM_4 to 0x04, RemoteKey.NUM_5 to 0x05,
            RemoteKey.NUM_6 to 0x06, RemoteKey.NUM_7 to 0x07, RemoteKey.NUM_8 to 0x08,
            RemoteKey.NUM_9 to 0x09,
        )
    )

    val all: List<IrBrandProfile> = listOf(samsung, lg, sony, tcl, hisense, vizio, philips, toshiba)

    fun profileFor(id: String): IrBrandProfile = all.firstOrNull { it.id == id } ?: samsung
}
