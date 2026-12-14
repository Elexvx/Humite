package com.elexvx.humite.catalog;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * Shared cover image validation, pixel-bomb guard, 2:3 aspect crop, and 800x1200 RGB JPEG
 * normalization reused across catalog cover replacement and upload staging.
 */
public final class CoverImageNormalizer {
    public static final int MAX_SOURCE_DIMENSION = 12_000;
    public static final long MAX_SOURCE_PIXELS = 80_000_000L;
    public static final int TARGET_WIDTH = 800;
    public static final int TARGET_HEIGHT = 1200;
    private static final double TARGET_RATIO = 2.0 / 3.0;

    public enum FailureReason {
        UNSUPPORTED_OR_TOO_LARGE,
        PROCESSING_FAILED
    }

    public static final class CoverValidationException extends RuntimeException {
        private final FailureReason reason;

        public CoverValidationException(FailureReason reason, Throwable cause) {
            super(reason.name(), cause);
            this.reason = reason;
        }

        public CoverValidationException(FailureReason reason) {
            this(reason, null);
        }

        public FailureReason reason() {
            return reason;
        }
    }

    private CoverImageNormalizer() {}

    public static BufferedImage readBoundedImage(ImageInputStream stream) {
        Iterator<ImageReader> readers = stream == null ? Collections.emptyIterator() : ImageIO.getImageReaders(stream);
        if (!readers.hasNext()) {
            throw new CoverValidationException(FailureReason.UNSUPPORTED_OR_TOO_LARGE);
        }
        ImageReader reader = readers.next();
        try {
            reader.setInput(stream);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width <= 0
                    || height <= 0
                    || width > MAX_SOURCE_DIMENSION
                    || height > MAX_SOURCE_DIMENSION
                    || (long) width * height > MAX_SOURCE_PIXELS) {
                throw new CoverValidationException(FailureReason.UNSUPPORTED_OR_TOO_LARGE);
            }
            BufferedImage source = reader.read(0);
            if (source == null) {
                throw new CoverValidationException(FailureReason.UNSUPPORTED_OR_TOO_LARGE);
            }
            return source;
        } catch (CoverValidationException exception) {
            throw exception;
        } catch (IOException exception) {
            throw new CoverValidationException(FailureReason.PROCESSING_FAILED, exception);
        } finally {
            reader.dispose();
        }
    }

    public static byte[] normalizeStandardCoverJpeg(byte[] bytes) {
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            BufferedImage source = readBoundedImage(stream);
            int cropWidth = source.getWidth();
            int cropHeight = source.getHeight();
            if ((double) cropWidth / cropHeight > TARGET_RATIO) {
                cropWidth = (int) Math.round(cropHeight * TARGET_RATIO);
            } else {
                cropHeight = (int) Math.round(cropWidth / TARGET_RATIO);
            }
            int x = (source.getWidth() - cropWidth) / 2;
            int y = (source.getHeight() - cropHeight) / 2;
            BufferedImage target = new BufferedImage(TARGET_WIDTH, TARGET_HEIGHT, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = target.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                graphics.drawImage(
                        source,
                        0,
                        0,
                        TARGET_WIDTH,
                        TARGET_HEIGHT,
                        x,
                        y,
                        x + cropWidth,
                        y + cropHeight,
                        null);
            } finally {
                graphics.dispose();
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ImageIO.write(target, "JPEG", output);
            return output.toByteArray();
        } catch (CoverValidationException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new CoverValidationException(FailureReason.PROCESSING_FAILED, exception);
        }
    }
}
