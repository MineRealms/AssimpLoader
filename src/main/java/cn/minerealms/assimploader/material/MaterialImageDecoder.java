package cn.minerealms.assimploader.material;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Read dimensions and subsample before allocating decoded avatar pixels, including JPEG sources. */
public final class MaterialImageDecoder {
    private MaterialImageDecoder() {}

    public static LabPbrPacker.Image read(InputStream source, int maximumDimension) throws IOException {
        if (maximumDimension < 1 || maximumDimension > 4096) throw new IllegalArgumentException("Invalid material image limit");
        try (var stream = new MemoryCacheImageInputStream(new LimitedInput(source))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("Unsupported model image encoding");
            var reader = readers.next();
            try {
                reader.setInput(stream, false, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width < 1 || height < 1 || width > 16384 || height > 16384 || (long) width * height > 268435456)
                    throw new IOException("Model image source exceeds 16384x16384 limit");
                int step = Math.max(1, (Math.max(width, height) + maximumDimension - 1) / maximumDimension);
                var parameters = reader.getDefaultReadParam(); parameters.setSourceSubsampling(step, step, 0, 0);
                var image = reader.read(0, parameters);
                if (image == null || image.getWidth() > maximumDimension || image.getHeight() > maximumDimension)
                    throw new IOException("Model image decoder exceeded the target pixel budget");
                try {
                    return LabPbrPacker.Image.generate(image.getWidth(), image.getHeight(), (x, y) -> {
                        int argb = image.getRGB(x, y);
                        return argb & 0xff00ff00 | (argb & 255) << 16 | (argb >>> 16 & 255);
                    });
                } finally { image.flush(); }
            } finally { reader.dispose(); }
        }
    }

    private static final class LimitedInput extends FilterInputStream {
        private long remaining = 64L * 1024 * 1024;
        LimitedInput(InputStream input) { super(input); }
        @Override public int read() throws IOException {
            int value = super.read(); if (value >= 0) consume(1); return value;
        }
        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
            int count = in.read(bytes, offset, (int) Math.min(length, remaining + 1));
            if (count > 0) consume(count); return count;
        }
        private void consume(int count) throws IOException {
            remaining -= count;
            if (remaining < 0) throw new IOException("Encoded model image exceeds 64 MiB limit");
        }
    }
}
