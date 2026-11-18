package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.report.service.PhotoRedactionImageRenderer.Box;
import com.ssafy.ssabangpalbang.report.service.PhotoRedactionImageRenderer.Rendered;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhotoRedactionImageRendererTest {

    private final PhotoRedactionImageRenderer renderer = new PhotoRedactionImageRenderer();

    @Test
    void 고른_영역만_검은색으로_칠하고_JPEG로_돌려준다() throws IOException {
        Rendered rendered = renderer.render(image("png", 200, 100, Color.WHITE), List.of(new Box(20, 10, 40, 30)));

        BufferedImage result = ImageIO.read(new ByteArrayInputStream(rendered.bytes()));
        assertThat(rendered.width()).isEqualTo(200);
        assertThat(rendered.height()).isEqualTo(100);
        assertThat(rendered.appliedBoxCount()).isEqualTo(1);
        assertThat(rendered.bytes()[0]).isEqualTo((byte) 0xFF);
        assertThat(rendered.bytes()[1]).isEqualTo((byte) 0xD8);
        assertThat(brightness(result.getRGB(40, 25))).isLessThan(30);
        assertThat(brightness(result.getRGB(150, 80))).isGreaterThan(225);
    }

    @Test
    void 이미지_밖으로_나간_영역은_안쪽만_칠하고_완전히_밖이면_건너뛴다() throws IOException {
        Rendered rendered = renderer.render(
                image("jpeg", 100, 100, Color.WHITE),
                List.of(new Box(90, 90, 50, 50), new Box(500, 500, 10, 10))
        );

        BufferedImage result = ImageIO.read(new ByteArrayInputStream(rendered.bytes()));
        assertThat(rendered.appliedBoxCount()).isEqualTo(1);
        assertThat(brightness(result.getRGB(95, 95))).isLessThan(30);
        assertThat(brightness(result.getRGB(50, 50))).isGreaterThan(225);
    }

    @Test
    void 겹치는_영역이_하나도_없거나_비어_있으면_400이다() throws IOException {
        byte[] input = image("png", 50, 50, Color.WHITE);

        assertThatThrownBy(() -> renderer.render(input, List.of(new Box(100, 100, 10, 10))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        assertThatThrownBy(() -> renderer.render(input, List.of()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void 이미지가_아니거나_지원하지_않는_형식이면_사본_원본_오류다() throws IOException {
        assertThatThrownBy(() -> renderer.render("not an image".getBytes(), List.of(new Box(0, 0, 1, 1))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.MEDIA_DERIVATIVE_SOURCE_INVALID);
        assertThatThrownBy(() -> renderer.render(image("bmp", 10, 10, Color.WHITE), List.of(new Box(0, 0, 1, 1))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.MEDIA_DERIVATIVE_SOURCE_INVALID);
    }

    @Test
    void 투명한_PNG는_흰_바탕으로_바꿔_저장한다() throws IOException {
        BufferedImage transparent = new BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(transparent, "png", output);

        Rendered rendered = renderer.render(output.toByteArray(), List.of(new Box(0, 0, 10, 10)));

        BufferedImage result = ImageIO.read(new ByteArrayInputStream(rendered.bytes()));
        assertThat(brightness(result.getRGB(30, 30))).isGreaterThan(225);
        assertThat(brightness(result.getRGB(5, 5))).isLessThan(30);
    }

    private static byte[] image(String format, int width, int height, Color fill) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(fill);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }

    private static int brightness(int rgb) {
        return (((rgb >> 16) & 0xff) + ((rgb >> 8) & 0xff) + (rgb & 0xff)) / 3;
    }
}
