package com.ssafy.ssabangpalbang.report.service;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * FE-004 작성자 추가 가림. 공개용 사본 위에 작성자가 고른 영역을 검은색으로 칠한 새 JPEG를 만든다.
 *
 * <p>좌표는 앱이 보여 준 사본 기준(EXIF 방향을 적용한 뒤) 픽셀이다. 결과에는 메타데이터를 남기지 않는다.
 * 영역이 이미지 밖으로 나가면 이미지 안쪽만 칠하고, 하나도 겹치지 않으면 400이다.</p>
 */
@Component
public class PhotoRedactionImageRenderer {

    static final long MAX_PIXELS = 40_000_000L;
    private static final Set<String> FORMATS = Set.of("jpeg", "png");
    private static final float JPEG_QUALITY = 0.9f;

    public record Box(int x, int y, int width, int height) {
    }

    public record Rendered(byte[] bytes, int width, int height, int appliedBoxCount) {
        public Rendered {
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }
    }

    public Rendered render(byte[] input, List<Box> boxes) {
        if (boxes == null || boxes.isEmpty()) {
            throw invalidBoxes();
        }
        BufferedImage decoded = decode(input);
        BufferedImage canvas = orient(decoded, orientation(input));
        Rectangle bounds = new Rectangle(0, 0, canvas.getWidth(), canvas.getHeight());

        int applied = 0;
        Graphics2D graphics = canvas.createGraphics();
        try {
            graphics.setColor(Color.BLACK);
            for (Box box : boxes) {
                Rectangle area = bounds.intersection(new Rectangle(box.x(), box.y(), box.width(), box.height()));
                if (area.isEmpty()) {
                    continue;
                }
                graphics.fill(area);
                applied++;
            }
        } finally {
            graphics.dispose();
        }
        if (applied == 0) {
            throw invalidBoxes();
        }
        return new Rendered(encodeJpeg(canvas), canvas.getWidth(), canvas.getHeight(), applied);
    }

    private BufferedImage decode(byte[] input) {
        if (input == null || input.length == 0) {
            throw sourceInvalid();
        }
        ImageReader reader = null;
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw sourceInvalid();
            }
            reader = readers.next();
            reader.setInput(stream, true, true);
            if (!FORMATS.contains(reader.getFormatName().toLowerCase())) {
                throw sourceInvalid();
            }
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) {
                throw sourceInvalid();
            }
            BufferedImage image = reader.read(0);
            if (image == null) {
                throw sourceInvalid();
            }
            return image;
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw sourceInvalid();
        } finally {
            if (reader != null) {
                reader.dispose();
            }
        }
    }

    private int orientation(byte[] bytes) {
        try {
            var directory = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes))
                    .getFirstDirectoryOfType(ExifIFD0Directory.class);
            Integer value = directory == null ? null : directory.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
            return value != null && value >= 1 && value <= 8 ? value : 1;
        } catch (Exception ignored) {
            return 1;
        }
    }

    /** EXIF 방향을 픽셀에 적용하고, 투명한 부분은 흰색으로 채운 RGB 이미지로 바꾼다. */
    private BufferedImage orient(BufferedImage source, int orientation) {
        int width = source.getWidth();
        int height = source.getHeight();
        boolean swap = orientation >= 5;
        BufferedImage target = new BufferedImage(
                swap ? height : width,
                swap ? width : height,
                BufferedImage.TYPE_INT_RGB
        );
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, target.getWidth(), target.getHeight());
        } finally {
            graphics.dispose();
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int dx = x;
                int dy = y;
                switch (orientation) {
                    case 2 -> dx = width - 1 - x;
                    case 3 -> {
                        dx = width - 1 - x;
                        dy = height - 1 - y;
                    }
                    case 4 -> dy = height - 1 - y;
                    case 5 -> {
                        dx = y;
                        dy = x;
                    }
                    case 6 -> {
                        dx = height - 1 - y;
                        dy = x;
                    }
                    case 7 -> {
                        dx = height - 1 - y;
                        dy = width - 1 - x;
                    }
                    case 8 -> {
                        dx = y;
                        dy = width - 1 - x;
                    }
                    default -> {
                    }
                }
                int argb = source.getRGB(x, y);
                int alpha = argb >>> 24;
                if (alpha < 255) {
                    argb = blendOnWhite(argb, alpha);
                }
                target.setRGB(dx, dy, argb);
            }
        }
        return target;
    }

    private static int blendOnWhite(int argb, int alpha) {
        int red = ((argb >> 16) & 0xff) * alpha / 255 + (255 - alpha);
        int green = ((argb >> 8) & 0xff) * alpha / 255 + (255 - alpha);
        int blue = (argb & 0xff) * alpha / 255 + (255 - alpha);
        return (0xff << 24) | (red << 16) | (green << 8) | blue;
    }

    private byte[] encodeJpeg(BufferedImage image) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (var output = new ByteArrayOutputStream();
             var stream = new MemoryCacheImageOutputStream(output)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), param);
            stream.flush();
            return output.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("Redacted photo encoding failed", exception);
        } finally {
            writer.dispose();
        }
    }

    private static BusinessException invalidBoxes() {
        return new BusinessException(ErrorCode.INVALID_INPUT_VALUE, Map.of("field", "boxes"));
    }

    private static BusinessException sourceInvalid() {
        return new BusinessException(ErrorCode.MEDIA_DERIVATIVE_SOURCE_INVALID);
    }
}
