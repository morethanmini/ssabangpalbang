package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.listing.dto.*;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.annotation.*;
import com.ssafy.ssabangpalbang.bmphoto.gateway.BmPhotoStorage;
import com.ssafy.ssabangpalbang.bmphoto.service.BmPhotoPolicy;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class ListingAppService {
    private final ListingDeliveryProperties gate;
    private final ListingFeedService disabled;
    private final ListingPublicationReader reader;
    private final ObjectProvider<BmPhotoStorage> storage;
    public ListingAppService(ListingDeliveryProperties gate,ListingFeedService disabled,ListingPublicationReader reader,ObjectProvider<BmPhotoStorage> storage){this.gate=gate;this.disabled=disabled;this.reader=reader;this.storage=storage;}
    public ListingFeedResponse feed(ListingFeedQuery query){
        var base=disabled.disabled(query);if(!gate.enabled()||!"DETAIL".equals(base.context().placement()))return base;
        return reader.feed(query,base.context());
    }
    public PublicListingDetail detail(long id){
        if(id<=0)throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        requireEnabled();return reader.detail(id);
    }
    /** Suspend any caller transaction: the reader must see a new committed snapshot after storage I/O. */
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public PhotoContent photo(long id,UUID assetId){
        if(id<=0||assetId==null)throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);requireEnabled();
        var before=reader.photo(id,assetId);var a=before.asset();var client=storage.getIfAvailable();
        if(client==null)throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        byte[] bytes;
        try{bytes=client.read(new BmPhotoStorage.VerifiedObject(a.key(),a.type(),a.size(),"verified"),BmPhotoPolicy.MAX_BYTES);}
        catch(BusinessException e){if(e.getErrorCode()==ErrorCode.BM_PHOTO_NOT_FOUND)throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);throw e;}
        requireEnabled();var after=reader.photo(id,assetId);if(!before.equals(after))throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
        if(bytes==null||bytes.length!=a.size()||!hash(bytes).equals(a.sha256()))throw new BusinessException(ErrorCode.BM_PHOTO_UNAVAILABLE);
        return new PhotoContent(bytes,a.type());
    }
    public record PhotoContent(byte[] bytes,String contentType){}
    private void requireEnabled(){if(!gate.enabled())throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);}
    private static String hash(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable");}}
}
