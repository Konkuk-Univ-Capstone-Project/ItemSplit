package com.capstone.itemsplit.support;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

/** Real, small images for upload tests (a signature alone is not a valid image). */
public final class TestImages {
    private TestImages() { }
    public static byte[] png() { return image("png"); }
    public static byte[] jpeg() { return image("jpg"); }
    private static byte[] image(String format) {
        try {
            var output = new ByteArrayOutputStream();
            if (!ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), format, output))
                throw new IllegalStateException("Missing image writer");
            return output.toByteArray();
        } catch (java.io.IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
