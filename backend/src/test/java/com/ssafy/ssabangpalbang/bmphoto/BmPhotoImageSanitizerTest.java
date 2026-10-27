package com.ssafy.ssabangpalbang.bmphoto;

import com.ssafy.ssabangpalbang.bmphoto.image.BmPhotoImageSanitizer;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.CRC32;
import static org.assertj.core.api.Assertions.*;

class BmPhotoImageSanitizerTest {
    final BmPhotoImageSanitizer sanitizer=new BmPhotoImageSanitizer();
    @Test void pngIsReencodedAndTextMetadataIsRemoved() throws Exception {
        byte[] input=withPngChunk(picture("png"),"tEXt","GPS\0private coordinate".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        var output=sanitizer.sanitize(input,"image/png");
        assertThat(output.width()).isEqualTo(64);assertThat(output.height()).isEqualTo(32);
        assertThat(output.contentType()).isEqualTo("image/png");
        assertThat(new String(output.bytes(),java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("private coordinate");
        assertThat(output.sha256()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(output.bytes())));
        byte[] modified=output.bytes();modified[0]=0;
        assertThat(output.bytes()[0]).isEqualTo((byte)0x89);
    }
    @ParameterizedTest @CsvSource({"1,64,32,RED","2,64,32,GREEN","3,64,32,WHITE","4,64,32,BLUE","5,32,64,RED","6,32,64,BLUE","7,32,64,WHITE","8,32,64,GREEN"})
    void exifOrientationIsAppliedAndExifIsRemoved(int orientation,int width,int height,String color) throws Exception {
        var output=sanitizer.sanitize(withExif(picture("jpg"),orientation),"image/jpeg");
        assertThat(output.width()).isEqualTo(width);assertThat(output.height()).isEqualTo(height);
        var image=ImageIO.read(new ByteArrayInputStream(output.bytes()));
        Color actual=new Color(image.getRGB(width/4,height/4));
        Color expected=switch(color){case "RED"->Color.RED;case "GREEN"->Color.GREEN;case "BLUE"->Color.BLUE;default->Color.WHITE;};
        assertThat(actual.getRed()).isCloseTo(expected.getRed(),within(35));
        assertThat(actual.getGreen()).isCloseTo(expected.getGreen(),within(35));
        assertThat(actual.getBlue()).isCloseTo(expected.getBlue(),within(35));
        assertThat(new String(output.bytes(),java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("Exif\0\0");
    }
    @Test void malformedOrMismatchedContentDoesNotBecomeReady() throws Exception {
        assertCode(()->sanitizer.sanitize(new byte[]{1,2,3},"image/jpeg"),ErrorCode.BM_PHOTO_INVALID);
        assertCode(()->sanitizer.sanitize(picture("png"),"image/jpeg"),ErrorCode.BM_PHOTO_INVALID);
        assertCode(()->sanitizer.sanitize(picture("jpg"),"image/webp"),ErrorCode.BM_PHOTO_UNSUPPORTED);
        assertCode(()->sanitizer.sanitize(new byte[0],"image/jpeg"),ErrorCode.BM_PHOTO_INVALID);
        assertCode(()->sanitizer.sanitize(new byte[10*1024*1024+1],"image/jpeg"),ErrorCode.BM_PHOTO_TOO_LARGE);
    }
    @Test void pixelBombIsRejectedBeforePixelAllocation() throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(new byte[]{(byte)137,80,78,71,13,10,26,10});
        byte[] header=ByteBuffer.allocate(13).putInt(24_000_001).putInt(1).put((byte)8).put((byte)2).put(new byte[3]).array();
        out.write(chunk("IHDR",header));out.write(chunk("IEND",new byte[0]));
        assertCode(()->sanitizer.sanitize(out.toByteArray(),"image/png"),ErrorCode.BM_PHOTO_TOO_LARGE);
    }
    @Test void animatedPngIsNotSilentlyReducedToFirstFrame() throws Exception {
        byte[] animated=withPngChunk(picture("png"),"acTL",ByteBuffer.allocate(8).putInt(2).putInt(0).array());
        assertCode(()->sanitizer.sanitize(animated,"image/png"),ErrorCode.BM_PHOTO_UNSUPPORTED);
    }
    private static byte[] picture(String format) throws IOException {
        BufferedImage image=new BufferedImage(64,32,BufferedImage.TYPE_INT_RGB);
        var graphics=image.createGraphics();
        graphics.setColor(Color.RED);graphics.fillRect(0,0,32,16);
        graphics.setColor(Color.GREEN);graphics.fillRect(32,0,32,16);
        graphics.setColor(Color.BLUE);graphics.fillRect(0,16,32,16);
        graphics.setColor(Color.WHITE);graphics.fillRect(32,16,32,16);graphics.dispose();
        ByteArrayOutputStream out=new ByteArrayOutputStream();ImageIO.write(image,format,out);return out.toByteArray();
    }
    private static byte[] withExif(byte[] jpeg,int orientation) throws IOException {
        byte[] tiff=ByteBuffer.allocate(26).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .put((byte)'I').put((byte)'I').putShort((short)42).putInt(8).putShort((short)1)
            .putShort((short)0x0112).putShort((short)3).putInt(1).putShort((short)orientation).putShort((short)0).putInt(0).array();
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(jpeg,0,2);out.write(new byte[]{(byte)255,(byte)225,0,34});
        out.write(new byte[]{69,120,105,102,0,0});out.write(tiff);out.write(jpeg,2,jpeg.length-2);return out.toByteArray();
    }
    private static byte[] withPngChunk(byte[] png,String type,byte[] data) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(png,0,33);out.write(chunk(type,data));out.write(png,33,png.length-33);return out.toByteArray();
    }
    private static byte[] chunk(String type,byte[] data) throws IOException {
        var out=new ByteArrayOutputStream();var stream=new DataOutputStream(out);byte[] name=type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        stream.writeInt(data.length);stream.write(name);stream.write(data);var crc=new CRC32();crc.update(name);crc.update(data);stream.writeInt((int)crc.getValue());return out.toByteArray();
    }
    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,ErrorCode expected) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class).satisfies(e->assertThat(((BusinessException)e).getErrorCode()).isEqualTo(expected));
    }
}
