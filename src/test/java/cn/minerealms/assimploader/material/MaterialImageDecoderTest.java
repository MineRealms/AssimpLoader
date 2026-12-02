package cn.minerealms.assimploader.material;

import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class MaterialImageDecoderTest {
    @Test void pngSubsamplingRetainsAbgrAlphaWithoutFullSizeOutput() throws Exception {
        var image = new BufferedImage(1024,512,BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0,0,0x78402010);
        var bytes = new ByteArrayOutputStream(); assertTrue(ImageIO.write(image,"png",bytes));
        var decoded = MaterialImageDecoder.read(new ByteArrayInputStream(bytes.toByteArray()),128);
        assertEquals(128,decoded.width());assertEquals(64,decoded.height());
        assertEquals(0x78102040,decoded.pixel(0,0));
    }

    @Test void jpegAndMalformedImagesHaveExplicitResults() throws Exception {
        var bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(8,4,BufferedImage.TYPE_INT_RGB),"jpeg",bytes));
        assertEquals(8,MaterialImageDecoder.read(new ByteArrayInputStream(bytes.toByteArray()),128).width());
        assertThrows(java.io.IOException.class,()->MaterialImageDecoder.read(new ByteArrayInputStream(new byte[]{1,2,3}),128));
    }
}
