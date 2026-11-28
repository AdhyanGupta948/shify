package com.shify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.LayerDrawable
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class LogoDeviceVerificationTest {

    private fun buildCircleMask(size: Int): Path {
        val c = size / 2f
        return Path().apply { addCircle(c, c, c, Path.Direction.CW) }
    }

    private fun buildSquircleMask(size: Int, exponent: Double = 4.0): Path {
        val r = size / 2f
        val path = Path()
        val steps = 180
        for (i in 0..steps) {
            val theta = (2.0 * Math.PI * i) / steps
            val ct = cos(theta)
            val st = sin(theta)
            val x = r + r * Math.signum(ct).toFloat() * abs(ct).pow(2.0 / exponent).toFloat()
            val y = r + r * Math.signum(st).toFloat() * abs(st).pow(2.0 / exponent).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    private fun buildTeardropMask(size: Int): Path {
        // Approximate Pixel/AOSP teardrop: rounded top-left, top-right, bottom-left; tighter bottom-right corner
        val s = size.toFloat()
        val r = s / 2f
        val corner = s * 0.14f
        val path = Path()
        val radii = floatArrayOf(
            r, r,       // top-left
            r, r,       // top-right
            corner, corner, // bottom-right sharp corner
            r, r        // bottom-left
        )
        path.addRoundRect(0f, 0f, s, s, radii, Path.Direction.CW)
        return path
    }

    private fun renderAdaptiveWithMask(
        adaptive: AdaptiveIconDrawable,
        outSizePx: Int,
        maskBuilder: (Int) -> Path
    ): Bitmap {
        // AdaptiveIconDrawable automatically maps the center 72/108 aperture into setBounds(0,0,w,h)
        val unmasked = Bitmap.createBitmap(outSizePx, outSizePx, Bitmap.Config.ARGB_8888)
        adaptive.setBounds(0, 0, outSizePx, outSizePx)
        adaptive.draw(Canvas(unmasked))

        val result = Bitmap.createBitmap(outSizePx, outSizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawPath(maskBuilder(outSizePx), paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(unmasked, 0f, 0f, paint)
        unmasked.recycle()
        return result
    }

    private fun renderMonochromeThemedIcon(
        adaptive: AdaptiveIconDrawable,
        outSizePx: Int,
        bgColor: Int,
        fgTint: Int,
        maskBuilder: (Int) -> Path
    ): Bitmap {
        val mono = adaptive.monochrome?.constantState?.newDrawable()?.mutate() ?: adaptive.monochrome?.mutate()
        assertNotNull("AdaptiveIconDrawable must provide monochrome layer", mono)
        mono!!.setTint(fgTint)
        val themedAdaptive = AdaptiveIconDrawable(android.graphics.drawable.ColorDrawable(bgColor), mono)
        return renderAdaptiveWithMask(themedAdaptive, outSizePx, maskBuilder)
    }

    @Test
    fun verifyAdaptiveMasksThemedMonochromeAndGenerateSheet() {
        val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
        val rawLauncher = ContextCompat.getDrawable(ctx, R.mipmap.ic_launcher)
        assertNotNull(rawLauncher)
        assertTrue(rawLauncher is AdaptiveIconDrawable)
        val adaptive = rawLauncher as AdaptiveIconDrawable

        // 1. Measure foreground content clipping against 72-unit visible circle, squircle, teardrop, and 66-unit safe circle
        val probeSize = 324 // 3x of 108dp
        val fgBmp = Bitmap.createBitmap(probeSize, probeSize, Bitmap.Config.ARGB_8888)
        adaptive.foreground.setBounds(0, 0, probeSize, probeSize)
        adaptive.foreground.draw(Canvas(fgBmp))

        var maxNormRadius = 0.0
        var outsideSafe66 = 0
        var outsideCircle72 = 0
        var outsideSquircle4 = 0
        var outsideTeardrop = 0

        val center = probeSize / 2.0
        val unitScale = probeSize / 108.0 // pixels per viewBox unit
        val safe66R = 33.0 * unitScale
        val vis72R = 36.0 * unitScale

        for (y in 0 until probeSize) {
            for (x in 0 until probeSize) {
                val px = fgBmp.getPixel(x, y)
                if (Color.alpha(px) > 20) {
                    val dx = x - center
                    val dy = y - center
                    val r = sqrt(dx * dx + dy * dy)
                    maxNormRadius = max(maxNormRadius, r / unitScale)
                    if (r > safe66R) outsideSafe66++
                    if (r > vis72R) outsideCircle72++

                    val sx = abs(dx) / vis72R
                    val sy = abs(dy) / vis72R
                    if (sx.pow(4.0) + sy.pow(4.0) > 1.0) outsideSquircle4++

                    if (dx > 0 && dy > 0) {
                        val cornerR = 72.0 * unitScale * 0.14
                        val innerHalf = vis72R - cornerR
                        val cx = max(0.0, dx - innerHalf)
                        val cy = max(0.0, dy - innerHalf)
                        if (sqrt(cx * cx + cy * cy) > cornerR) outsideTeardrop++
                    } else if (r > vis72R) {
                        outsideTeardrop++
                    }
                }
            }
        }
        Log.i(
            "SHIFY_LOGO_VERIFY",
            "Foreground maxRadius=$maxNormRadius/54 (safe=33.0), outsideSafe66Px=$outsideSafe66, " +
                "outsideCircle72Px=$outsideCircle72, outsideSquirclePx=$outsideSquircle4, outsideTeardropPx=$outsideTeardrop"
        )
        fgBmp.recycle()

        // 2. Render visual verification grid sheet on real Android 17 device
        val sheetW = 1080
        val sheetH = 1480
        val sheet = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)

        // Top half light wallpaper (#F2EDE2 bone), bottom half dark (#12101A ink)
        val bgPaint = Paint()
        bgPaint.color = Color.parseColor("#F2EDE2")
        c.drawRect(0f, 0f, sheetW.toFloat(), 620f, bgPaint)
        bgPaint.color = Color.parseColor("#12101A")
        c.drawRect(0f, 620f, sheetW.toFloat(), sheetH.toFloat(), bgPaint)

        val labelPaintDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#12101A")
            textSize = 28f
        }
        val labelPaintLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F2EDE2")
            textSize = 28f
        }

        val iconSize = 180
        val xs = listOf(60, 300, 540, 780)
        // Row 1 (light bg): Circle, Squircle, Teardrop, Themed Light
        c.drawText("LIGHT: CIRCLE       SQUIRCLE     TEARDROP    THEMED", 60f, 60f, labelPaintDark)
        val lightIcons = listOf(
            renderAdaptiveWithMask(adaptive, iconSize) { buildCircleMask(it) },
            renderAdaptiveWithMask(adaptive, iconSize) { buildSquircleMask(it, 4.0) },
            renderAdaptiveWithMask(adaptive, iconSize) { buildTeardropMask(it) },
            renderMonochromeThemedIcon(adaptive, iconSize, Color.parseColor("#E3EAD0"), Color.parseColor("#354800")) { buildCircleMask(it) }
        )
        lightIcons.forEachIndexed { idx, bmp ->
            c.drawBitmap(bmp, xs[idx].toFloat(), 95f, null)
            bmp.recycle()
        }

        // Row 2 (light bg): 48px, 36px, 24px (with 3x magnified view next to them)
        c.drawText("LEGIBILITY (48px, 36px, 24px on light)", 60f, 345f, labelPaintDark)
        listOf(48, 36, 24).forEachIndexed { i, sz ->
            val small = renderAdaptiveWithMask(adaptive, sz) { buildSquircleMask(it, 4.0) }
            c.drawBitmap(small, (60 + i * 160).toFloat(), 390f, null)
            small.recycle()
        }

        // Row 3 (dark bg): Circle, Squircle, Teardrop, Themed Dark
        c.drawText("DARK:  CIRCLE       SQUIRCLE     TEARDROP    THEMED", 60f, 680f, labelPaintLight)
        val darkIcons = listOf(
            renderAdaptiveWithMask(adaptive, iconSize) { buildCircleMask(it) },
            renderAdaptiveWithMask(adaptive, iconSize) { buildSquircleMask(it, 4.0) },
            renderAdaptiveWithMask(adaptive, iconSize) { buildTeardropMask(it) },
            renderMonochromeThemedIcon(adaptive, iconSize, Color.parseColor("#2A311C"), Color.parseColor("#C8FF2E")) { buildSquircleMask(it, 4.0) }
        )
        darkIcons.forEachIndexed { idx, bmp ->
            c.drawBitmap(bmp, xs[idx].toFloat(), 715f, null)
            bmp.recycle()
        }

        // Row 4 (dark bg): 48px, 36px, 24px + Notification S icon (24dp ~72px at 450dpi) + Splash Tile
        c.drawText("SIZES + NOTIF S + SPLASH LOGO", 60f, 965f, labelPaintLight)
        listOf(48, 36, 24).forEachIndexed { i, sz ->
            val small = renderAdaptiveWithMask(adaptive, sz) { buildCircleMask(it) }
            c.drawBitmap(small, (60 + i * 130).toFloat(), 1020f, null)
            small.recycle()
        }

        val notif = ContextCompat.getDrawable(ctx, R.drawable.ic_notification)!!
        notif.setBounds(480, 1005, 480 + 72, 1005 + 72)
        notif.draw(c)

        val splash = ContextCompat.getDrawable(ctx, R.drawable.ic_splash_logo)!!
        splash.setBounds(650, 990, 650 + 360, 990 + 360)
        splash.draw(c)
        // Draw 192/288 splash safe circle outline in subtle white to visually check splash rounding margin
        val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = ColorUtils.setAlphaComponent(Color.WHITE, 90)
        }
        c.drawCircle(650f + 180f, 990f + 180f, 360f / 3f, guidePaint)

        val outValues = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "shify_logo_verify_sheet_${System.currentTimeMillis()}.png")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SHIFYVerify")
        }
        val resolver = ctx.contentResolver
        val outUri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, outValues)
        assertNotNull("Failed to create MediaStore PNG for verification sheet", outUri)
        resolver.openOutputStream(outUri!!)?.use { out ->
            sheet.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val sheetName = outValues.getAsString(android.provider.MediaStore.Images.Media.DISPLAY_NAME)
        sheet.recycle()
        Log.i("SHIFY_LOGO_VERIFY", "Saved verification sheet to /sdcard/Pictures/SHIFYVerify/$sheetName")
    }
}
