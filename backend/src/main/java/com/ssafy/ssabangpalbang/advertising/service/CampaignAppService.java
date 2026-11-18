package com.ssafy.ssabangpalbang.advertising.service;

import com.ssafy.ssabangpalbang.advertising.dto.request.CampaignFeedQuery;
import com.ssafy.ssabangpalbang.advertising.dto.response.*;
import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoStorage;
import com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoPolicy;
import com.ssafy.ssabangpalbang.global.error.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** No transaction spans storage I/O. The second reader call must observe a new committed snapshot. */
@Service
public class CampaignAppService {
    private final CampaignDeliveryProperties gate;private final CampaignFeedService disabled;private final CampaignPublicationReader reader;private final ObjectProvider<BmPhotoStorage> storage;
    public CampaignAppService(CampaignDeliveryProperties gate,CampaignFeedService disabled,CampaignPublicationReader reader,ObjectProvider<BmPhotoStorage> storage){this.gate=gate;this.disabled=disabled;this.reader=reader;this.storage=storage;}
    public CampaignFeedResponse feed(CampaignFeedQuery query){
        if(!gate.enabled())return disabled.disabled(query);
        if(query==null)invalid();query.validate();return reader.feed(query);
    }
    public CampaignDetailResponse detail(long id){checkId(id);requireEnabled();return reader.detail(id);}
    public PhotoContent photo(long id,UUID assetId){
        checkId(id);if(assetId==null)invalid();requireEnabled();var before=reader.photo(id,assetId);var a=before.asset();
        var client=storage.getIfAvailable();if(client==null)throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        byte[] bytes;
        try{bytes=client.read(new BmPhotoStorage.VerifiedObject(a.key(),a.type(),a.size(),"verified"),BmPhotoPolicy.MAX_BYTES);}
        catch(BusinessException e){if(e.getErrorCode()==ErrorCode.BM_PHOTO_NOT_FOUND)notFound();throw e;}
        requireEnabled();var after=reader.photo(id,assetId);if(!before.equals(after))notFound();
        if(bytes==null||bytes.length!=a.size()||!hash(bytes).equals(a.sha256()))throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        return new PhotoContent(bytes,a.type());
    }
    public record PhotoContent(byte[] bytes,String contentType) {}
    private void requireEnabled(){if(!gate.enabled())notFound();}
    private static void checkId(long id){if(id<=0)invalid();}
    private static String hash(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable");}}
    private static void notFound(){throw new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND);}
    private static void invalid(){throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
