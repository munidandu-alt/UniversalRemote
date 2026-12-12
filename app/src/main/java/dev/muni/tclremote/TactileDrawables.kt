package dev.muni.tclremote

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable

/**
 * Programmatic 3D sculpted physical-remote drawables (molded rubber keys, beveled chassis,
 * recessed rocker trenches, concave D-pad ring, convex OK dome, and glowing IR LED).
 */
object TactileDrawables {

    private fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun remoteChassis(ctx: Context, skin: RemoteSkin): Drawable {
        val radius = dp(ctx, 28f).toFloat()
        val outer = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(skin.bodyTop, skin.bodyBottom)
        ).apply {
            cornerRadius = radius
            setStroke(dp(ctx, 1.5f), skin.bodyBorder)
        }
        return outer
    }

    fun recessedWell(ctx: Context, skin: RemoteSkin, cornerDp: Float = 16f): Drawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, cornerDp).toFloat()
            setColor(skin.wellBg)
            setStroke(dp(ctx, 1f), skin.wellBorder)
        }

    fun sculptedKey(
        ctx: Context,
        topColor: Int,
        bottomColor: Int,
        edgeColor: Int,
        shadowColor: Int,
        rippleColor: Int,
        cornerDp: Float = 12f,
        oval: Boolean = false,
    ): Drawable {
        val radius = dp(ctx, cornerDp).toFloat()
        val shadow = GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) cornerRadius = radius
            setColor(shadowColor)
        }
        val cap = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(topColor, bottomColor)
        ).apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) cornerRadius = radius
            setStroke(dp(ctx, 1f), edgeColor)
        }
        val layers = LayerDrawable(arrayOf(shadow, cap))
        val lip = dp(ctx, 2.5f)
        layers.setLayerInset(0, 0, lip, 0, 0)
        layers.setLayerInset(1, 0, 0, 0, lip)

        val mask = GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) cornerRadius = radius
            setColor(0xFFFFFFFF.toInt())
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor), layers, mask)
    }

    fun standardKey(ctx: Context, skin: RemoteSkin, cornerDp: Float = 12f, oval: Boolean = false): Drawable =
        sculptedKey(ctx, skin.keyTop, skin.keyBottom, skin.keyEdge, skin.keyShadow, skin.rippleColor, cornerDp, oval)

    fun powerKey(ctx: Context, skin: RemoteSkin): Drawable =
        sculptedKey(
            ctx,
            skin.powerTop,
            skin.powerBottom,
            0x55FFFFFF,
            skin.powerShadow,
            0x55FFFFFF,
            cornerDp = 16f,
            oval = false
        )

    fun dpadRing(ctx: Context, skin: RemoteSkin): Drawable {
        val shadow = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(skin.keyShadow)
        }
        val ring = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(skin.dpadTop, skin.dpadBottom)
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(ctx, 1.5f), skin.dpadStroke)
        }
        val layers = LayerDrawable(arrayOf(shadow, ring))
        val lip = dp(ctx, 3.5f)
        layers.setLayerInset(0, 0, lip, 0, 0)
        layers.setLayerInset(1, 0, 0, 0, lip)
        return layers
    }

    fun okDome(ctx: Context, skin: RemoteSkin): Drawable {
        val shadow = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(skin.keyShadow)
        }
        val dome = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(skin.okTop, skin.okBottom)
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(ctx, 2.5f), skin.okRing)
        }
        val layers = LayerDrawable(arrayOf(shadow, dome))
        val lip = dp(ctx, 2.5f)
        layers.setLayerInset(0, 0, lip, 0, 0)
        layers.setLayerInset(1, 0, 0, 0, lip)
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFFFFFFFF.toInt())
        }
        return RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), layers, mask)
    }

    fun rockerBar(ctx: Context, skin: RemoteSkin): Drawable {
        val shadow = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 26f).toFloat()
            setColor(skin.keyShadow)
        }
        val body = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(skin.keyTop, skin.keyBottom, skin.keyTop)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 26f).toFloat()
            setStroke(dp(ctx, 1.2f), skin.keyEdge)
        }
        val layers = LayerDrawable(arrayOf(shadow, body))
        val lip = dp(ctx, 3f)
        layers.setLayerInset(0, 0, lip, 0, 0)
        layers.setLayerInset(1, 0, 0, 0, lip)
        return layers
    }

    fun rockerEndRipple(ctx: Context, skin: RemoteSkin): Drawable {
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 22f).toFloat()
            setColor(0xFFFFFFFF.toInt())
        }
        return RippleDrawable(ColorStateList.valueOf(skin.rippleColor), null, mask)
    }

    fun segmentPill(ctx: Context, skin: RemoteSkin): Drawable {
        val selected = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 14f).toFloat()
            setColor(skin.segmentActiveBg)
            setStroke(dp(ctx, 1f), skin.keyEdge)
        }
        val normal = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 14f).toFloat()
            setColor(0x00000000)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), selected)
            addState(intArrayOf(), normal)
        }
    }

    fun colorKey(ctx: Context, color: Int, skin: RemoteSkin): Drawable {
        val dark = darken(color, 0.72f)
        val edge = lighten(color, 0.2f)
        return sculptedKey(ctx, color, dark, edge, skin.keyShadow, 0x44FFFFFF, cornerDp = 9f)
    }

    fun appChip(ctx: Context, accentColor: Int, skin: RemoteSkin): Drawable {
        val dark = darken(accentColor, 0.68f)
        val edge = lighten(accentColor, 0.16f)
        return sculptedKey(ctx, accentColor, dark, edge, skin.keyShadow, 0x44FFFFFF, cornerDp = 10f)
    }

    fun ledDot(color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    fun netCellRipple(ctx: Context, skin: RemoteSkin): Drawable {
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 10f).toFloat()
            setColor(0xFFFFFFFF.toInt())
        }
        return RippleDrawable(ColorStateList.valueOf(skin.rippleColor), null, mask)
    }

    fun swatchCircle(ctx: Context, fillColor: Int, strokeColor: Int): Drawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(dp(ctx, 1.5f), strokeColor)
        }

    private fun darken(color: Int, factor: Float): Int {
        val a = (color ushr 24) and 0xFF
        val r = (((color ushr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((color ushr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((color and 0xFF) * factor).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun lighten(color: Int, amount: Float): Int {
        val a = (color ushr 24) and 0xFF
        val r = (((color ushr 16) and 0xFF) + (255 * amount).toInt()).coerceIn(0, 255)
        val g = (((color ushr 8) and 0xFF) + (255 * amount).toInt()).coerceIn(0, 255)
        val b = ((color and 0xFF) + (255 * amount).toInt()).coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }
}
