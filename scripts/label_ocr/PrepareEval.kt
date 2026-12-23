package club.touchtech.openmemeband.ui.nutrition
import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import java.io.File
fun main() {
    generateSequence(::readLine).forEach { line ->
        val (path, out, adaptive) = line.split("\t")
        val b = ImageIO.read(File(path))
        val r = prepareLabelRaster(b.width,b.height,b.getRGB(0,0,b.width,b.height,null,0,b.width),adaptive.toBoolean())
        val i = BufferedImage(r.width,r.height,BufferedImage.TYPE_INT_RGB)
        i.setRGB(0,0,r.width,r.height,r.pixels,0,r.width)
        ImageIO.write(i,"png",File(out))
    }
}
