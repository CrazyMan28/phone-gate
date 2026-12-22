package dev.kihi.phonegate.data.phone

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import dev.kihi.phonegate.data.mcp.Picture
import dev.kihi.phonegate.data.mcp.PictureShrinker
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import kotlin.math.roundToInt

class BitmapShrinker @Inject constructor() : PictureShrinker {
    override fun shrink(png: ByteArray): Picture {
        val full = BitmapFactory.decodeByteArray(png, 0, png.size) ?: throw IOException("The screenshot could not be read.")
        val factor = minOf(1.0, LONG_SIDE.toDouble() / maxOf(full.width, full.height))
        val small = if (factor == 1.0) full else full.scale((full.width * factor).roundToInt(), (full.height * factor).roundToInt())
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return Picture(out.toByteArray(), "image/jpeg", small.width, small.height, full.width, full.height)
    }

    private companion object {
        // Agents shrink larger pictures by themselves, and then their coordinates no longer match ours.
        const val LONG_SIDE = 1_568
    }
}
