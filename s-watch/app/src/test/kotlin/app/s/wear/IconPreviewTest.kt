package app.s.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders the launcher logo and checks the app name. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class IconPreviewTest {
    @Test fun logo() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals("Seed", c.getString(R.string.app_name))
        val d = c.getDrawable(R.drawable.s_icon)!!
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 512, 512); d.draw(Canvas(bmp))
        val out = System.getProperty("preview.out").orEmpty()
        if (out.isNotEmpty()) { File(out).mkdirs(); File(out, "logo.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
}
