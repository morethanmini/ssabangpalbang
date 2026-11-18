package com.ssafy.ssabangpalbang.bmphoto.domain;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name="bm_photo_operation") @Getter @NoArgsConstructor(access=AccessLevel.PROTECTED)
public class BmPhotoOperation {
    @Id private UUID id;
    @Column(name="actor_admin_id",nullable=false,updatable=false) private Long actorAdminId;
    @Column(name="collection_id",nullable=false,updatable=false) private UUID collectionId;
    @Column(nullable=false,updatable=false,length=20) private String kind;
    @Column(name="client_request_id",nullable=false,updatable=false) private UUID clientRequestId;
    @Column(nullable=false,updatable=false,length=64) private String fingerprint;
    @Column(nullable=false,length=20) private String state;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition="jsonb") private String result;
    @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
    public static BmPhotoOperation pending(UUID id,Long actor,UUID collection,String kind,UUID request,String fingerprint,Instant now) {
        var op=new BmPhotoOperation();op.id=id;op.actorAdminId=actor;op.collectionId=collection;
        op.kind=kind;op.clientRequestId=request;op.fingerprint=fingerprint;op.state="PENDING";op.createdAt=now;return op;
    }
    public void requireFingerprint(String value) {
        if(!fingerprint.equals(value))throw new BusinessException(ErrorCode.BM_PHOTO_CONFLICT);
    }
}
