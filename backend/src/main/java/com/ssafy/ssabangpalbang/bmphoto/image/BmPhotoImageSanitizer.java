package com.ssafy.ssabangpalbang.bmphoto.image;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoPolicy;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.springframework.stereotype.Component;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Decodes untrusted input within byte/pixel bounds, then writes a new metadata-free image. */
@Component
public class BmPhotoImageSanitizer {
    public record SanitizedImage(byte[] bytes,String contentType,int width,int height,String sha256) {
        public SanitizedImage { bytes=bytes.clone(); }
        @Override public byte[] bytes() { return bytes.clone(); }
    }
    public SanitizedImage sanitize(byte[] input,String expectedType) {
        if(input==null)BmPhotoPolicy.invalid();
        BmPhotoPolicy.validateUpload(expectedType,input.length);
        if("image/png".equals(expectedType))rejectAnimatedPng(input);
        ImageReader reader=null;
        try(var stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
            var readers=ImageIO.getImageReaders(stream);
            if(!readers.hasNext())BmPhotoPolicy.invalid();
            reader=readers.next();reader.setInput(stream,true,true);
            String actual=reader.getFormatName();
            if(!("image/png".equals(expectedType)&&"png".equalsIgnoreCase(actual)
                    ||"image/jpeg".equals(expectedType)&&"jpeg".equalsIgnoreCase(actual)))BmPhotoPolicy.invalid();
            int width=reader.getWidth(0),height=reader.getHeight(0);
            if(width<1||height<1||(long)width*height>BmPhotoPolicy.MAX_PIXELS)BmPhotoPolicy.fail(ErrorCode.BM_PHOTO_TOO_LARGE);
            BufferedImage decoded=reader.read(0);
            if(decoded==null)BmPhotoPolicy.invalid();
            BufferedImage oriented=orient(decoded,orientation(input));
            var output=new LimitedOutput();
            if(!ImageIO.write(oriented,"image/png".equals(expectedType)?"png":"jpeg",output))BmPhotoPolicy.invalid();
            byte[] bytes=output.toByteArray();
            return new SanitizedImage(bytes,expectedType,oriented.getWidth(),oriented.getHeight(),
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch(BusinessException e) { throw e; }
        catch(Exception e) { throw new BusinessException(ErrorCode.BM_PHOTO_INVALID); }
        finally { if(reader!=null)reader.dispose(); }
    }
    private int orientation(byte[] bytes) {
        try {
            var directory=ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes)).getFirstDirectoryOfType(ExifIFD0Directory.class);
            Integer value=directory==null?null:directory.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
            return value!=null&&value>=1&&value<=8?value:1;
        } catch(Exception ignored) { return 1; }
    }
    private BufferedImage orient(BufferedImage source,int orientation) {
        int w=source.getWidth(),h=source.getHeight();boolean swap=orientation>=5;
        var target=new BufferedImage(swap?h:w,swap?w:h,source.getColorModel().hasAlpha()?BufferedImage.TYPE_INT_ARGB:BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
            int dx=x,dy=y;
            switch(orientation) {
                case 2->{dx=w-1-x;}
                case 3->{dx=w-1-x;dy=h-1-y;}
                case 4->{dy=h-1-y;}
                case 5->{dx=y;dy=x;}
                case 6->{dx=h-1-y;dy=x;}
                case 7->{dx=h-1-y;dy=w-1-x;}
                case 8->{dx=y;dy=w-1-x;}
                default->{}
            }
            target.setRGB(dx,dy,source.getRGB(x,y));
        }
        return target;
    }
    private void rejectAnimatedPng(byte[] bytes) {
        if(bytes.length<8)return;
        int offset=8;
        while(offset<=bytes.length-12) {
            long size=Integer.toUnsignedLong(ByteBuffer.wrap(bytes,offset,4).getInt());
            if(size>bytes.length-offset-12L)BmPhotoPolicy.invalid();
            if(bytes[offset+4]=='a'&&bytes[offset+5]=='c'&&bytes[offset+6]=='T'&&bytes[offset+7]=='L')
                BmPhotoPolicy.fail(ErrorCode.BM_PHOTO_UNSUPPORTED);
            offset+=(int)size+12;
        }
    }
    private static final class LimitedOutput extends ByteArrayOutputStream {
        @Override public synchronized void write(int b) {
            if(count>=BmPhotoPolicy.MAX_BYTES)BmPhotoPolicy.fail(ErrorCode.BM_PHOTO_TOO_LARGE);super.write(b);
        }
        @Override public synchronized void write(byte[] b,int off,int len) {
            if((long)count+len>BmPhotoPolicy.MAX_BYTES)BmPhotoPolicy.fail(ErrorCode.BM_PHOTO_TOO_LARGE);super.write(b,off,len);
        }
    }
}
