package com.ssafy.ssabangpalbang.identityverification.flow;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider.*;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationRequests.Start;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationSettings.Mode;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationViews.*;
import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;

/** Persistent member-bound flow. All external lookup happens outside database transactions. */
public class IdentityVerificationFlow {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final IdentityVerificationSettings settings;
    private final ObjectProvider<VerifiedIdentityProvider> providers;
    private final VerifiedNameCipher cipher;
    private final ResidenceEvidenceProperties evidence;
    private final TransactionTemplate transaction;

    public IdentityVerificationFlow(JdbcTemplate jdbc,PlatformTransactionManager manager,Clock clock,
            IdentityVerificationSettings settings,ObjectProvider<VerifiedIdentityProvider> providers,
            VerifiedNameCipher cipher,ResidenceEvidenceProperties evidence){
        this.jdbc=jdbc;this.clock=clock;this.settings=settings;this.providers=providers;this.cipher=cipher;this.evidence=evidence;
        transaction=new TransactionTemplate(manager);transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public StartView start(long member,Start request){
        configuredProvider();
        if(request==null || !"RESIDENCY".equals(request.purpose()) || !Boolean.TRUE.equals(request.consentAccepted())
                || !settings.consentVersion().equals(request.consentVersion()))throw error(ErrorCode.INVALID_INPUT_VALUE);
        return tx(()->{
            activeMember(member);Instant now=clock.instant();
            var open=jdbc.query("SELECT * FROM identity_verification_request WHERE member_id=? AND status IN ('PENDING','VERIFIED') FOR UPDATE",this::map,member);
            for(var row:open){
                if(now.isBefore(row.expires()) && row.mode()==settings.mode() && row.consent().equals(request.consentVersion()))return startView(row);
                terminal(row,now.isBefore(row.expires())?"CANCELLED":"EXPIRED",now);
            }
            UUID id=UUID.randomUUID();Instant expires=now.plus(settings.requestTtl());
            jdbc.update("INSERT INTO identity_verification_request(id,member_id,mode,status,consent_version,created_at,expires_at,destroy_after) VALUES(?,?,?,'PENDING',?,?,?,?)",
                    id,member,settings.mode().name(),settings.consentVersion(),ts(now),ts(expires),ts(expires));
            return startView(owned(member,id));
        });
    }

    public StatusView status(long member,UUID id){
        return tx(()->{activeMember(member);return view(expire(owned(member,id),clock.instant()));});
    }

    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public StatusView complete(long member,UUID id){
        var provider=configuredProvider();
        Row snapshot=tx(()->{activeMember(member);return expire(owned(member,id),clock.instant());});
        if(!snapshot.state().equals("PENDING"))return view(snapshot);
        VerifiedIdentityProvider.IdentityResult result;
        boolean unavailable=false;
        try{result=provider.lookupIdentity(reference(id));}catch(RuntimeException ignored){result=null;unavailable=true;}
        final var lookup=result;
        final boolean retryable=unavailable;
        var response=tx(()->{
            activeMember(member);Row row=expire(owned(member,id),clock.instant());
            if(!row.state().equals("PENDING"))return view(row);
            if(retryable)return null;
            var metadata=lookup==null?null:lookup.metadata();
            if(metadata==null || !expectedCode(row).equals(metadata.providerCode()) || !reference(id).equals(metadata.providerReference()) || metadata.status()==null){
                terminal(row,"FAILED",clock.instant());return view(owned(member,id));
            }
            if(metadata.status()==ProviderStatus.PENDING)return view(row);
            if(metadata.status()!=ProviderStatus.SUCCEEDED){
                terminal(row,metadata.status()==ProviderStatus.CANCELLED?"CANCELLED":"FAILED",clock.instant());return view(owned(member,id));
            }
            Instant verified=metadata.completedAt(),now=clock.instant();
            if(verified==null || verified.isBefore(row.created()) || verified.isAfter(now) || !verified.isBefore(row.expires())
                    || !VerifiedIdentityProvider.validName(lookup.verifiedName())){
                terminal(row,"FAILED",now);return view(owned(member,id));
            }
            String encrypted=cipher.encrypt(id,member,lookup.verifiedName());
            jdbc.update("UPDATE identity_verification_request SET status='VERIFIED',verified_at=?,name_ciphertext=?,destroy_after=expires_at WHERE id=?",
                    ts(verified),encrypted,id);
            return view(owned(member,id));
        });
        // The transaction commits expiry/cancellation before an unavailable response is raised.
        if(response==null)throw error(ErrorCode.IDENTITY_VERIFICATION_UNAVAILABLE);
        return response;
    }

    public StatusView cancel(long member,UUID id){
        return tx(()->{activeMember(member);Row row=owned(member,id);
            if(row.application()!=null)throw error(ErrorCode.IDENTITY_VERIFICATION_STATE_CONFLICT);
            if(open(row))terminal(row,"CANCELLED",clock.instant());return view(owned(member,id));});
    }

    /** BE-075: caller locks member then its owned application, and inserts/updates application in THIS transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public Claim claimForResidence(long member,UUID id,UUID application){
        callerTransaction();if(application==null)throw error(ErrorCode.INVALID_INPUT_VALUE);
        configuredProvider();activeMember(member);Row row=owned(member,id);
        if(row.mode()!=Mode.LIVE)throw error(ErrorCode.IDENTITY_VERIFICATION_STATE_CONFLICT);
        if(row.state().equals("CLAIMED") && application.equals(row.application()))return new Claim(id,application,row.verified());
        if(!row.state().equals("VERIFIED") || !clock.instant().isBefore(row.expires()) || row.encrypted()==null
                || row.destroyed()!=null)throw error(ErrorCode.IDENTITY_VERIFICATION_STATE_CONFLICT);
        if(!jdbc.queryForList("SELECT id FROM identity_verification_request WHERE application_id=?",UUID.class,application).isEmpty())
            throw error(ErrorCode.IDENTITY_VERIFICATION_STATE_CONFLICT);
        jdbc.update("UPDATE identity_verification_request SET status='CLAIMED',application_id=?,destroy_after=NULL WHERE id=?",application,id);
        return new Claim(id,application,row.verified());
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void finalizeResidence(UUID application,Instant decidedAt){
        callerTransaction();Row row=byApplication(application);
        if(!row.state().equals("CLAIMED") || decidedAt==null || decidedAt.isBefore(row.verified()) || decidedAt.isAfter(clock.instant()))
            throw error(ErrorCode.IDENTITY_VERIFICATION_STATE_CONFLICT);
        Instant first=row.decided()==null?decidedAt:row.decided();
        Instant until=first.plus(settings.retentionAfterDecision());
        if(row.destroyAfter()!=null && row.destroyAfter().isBefore(until))until=row.destroyAfter();
        jdbc.update("UPDATE identity_verification_request SET decided_at=?,destroy_after=? WHERE id=?",ts(first),ts(until),row.id());
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void cancelResidence(UUID application){callerTransaction();terminal(byApplication(application),"CANCELLED",clock.instant());}

    public VerifiedName verifiedName(AdminPrincipal admin,UUID id){
        if(admin==null || admin.adminId()==null)throw error(ErrorCode.FORBIDDEN);
        if(!admin.permissions().contains(AdminPermission.REVIEW) || !evidence.isReviewer(admin.adminId())){
            tx(()->{audit(admin,id,"DENIED");return null;});throw error(ErrorCode.FORBIDDEN);
        }
        var result=tx(()->{
            var rows=jdbc.query("SELECT * FROM identity_verification_request WHERE id=? FOR UPDATE",this::map,id);
            if(rows.isEmpty()){audit(admin,id,"DENIED");return null;}
            Row row=rows.get(0);Instant now=clock.instant();
            if(!row.state().equals("CLAIMED") || row.encrypted()==null || row.destroyed()!=null
                    || row.destroyAfter()!=null && !now.isBefore(row.destroyAfter())){
                if(row.encrypted()!=null && row.destroyAfter()!=null && !now.isBefore(row.destroyAfter())){
                    if(open(row))terminal(row,"EXPIRED",now);else erase(row,now);
                }
                audit(admin,id,"DENIED");return null;
            }
            String name;
            try{name=cipher.decrypt(id,row.member(),row.encrypted());}catch(RuntimeException ignored){audit(admin,id,"DENIED");return null;}
            audit(admin,id,"VIEWED");return new VerifiedName(name);
        });
        if(result==null)throw error(ErrorCode.IDENTITY_VERIFICATION_NOT_FOUND);return result;
    }

    /** Runs even when api-enabled=false. SKIP LOCKED allows concurrent cleanup workers. */
    public int purgeDue(){
        return tx(()->{
            Instant now=clock.instant();
            var rows=jdbc.query("""
                SELECT * FROM identity_verification_request
                WHERE (status IN ('PENDING','VERIFIED') AND expires_at<=?)
                   OR (name_ciphertext IS NOT NULL AND destroy_after<=?)
                ORDER BY COALESCE(destroy_after,expires_at),id LIMIT 100 FOR UPDATE SKIP LOCKED
                """,this::map,ts(now),ts(now));
            for(var row:rows){if(open(row))terminal(row,"EXPIRED",now);else erase(row,now);}
            jdbc.update("DELETE FROM identity_verification_access WHERE created_at<?",ts(now.atZone(ZoneOffset.UTC).minusYears(1).toInstant()));
            return rows.size();
        });
    }

    private VerifiedIdentityProvider configuredProvider(){
        if(!settings.apiEnabled())throw error(ErrorCode.IDENTITY_VERIFICATION_UNAVAILABLE);
        var provider=providers.getIfAvailable();
        try{if(provider!=null && ("PORTONE_V2_"+settings.mode().name()).equals(provider.code()))return provider;}
        catch(RuntimeException ignored){}
        throw error(ErrorCode.IDENTITY_VERIFICATION_UNAVAILABLE);
    }
    private void activeMember(long member){
        if(jdbc.queryForList("SELECT id FROM member WHERE id=? AND status='ACTIVE' AND deleted_at IS NULL FOR UPDATE",Long.class,member).isEmpty())
            throw error(ErrorCode.UNAUTHORIZED);
    }
    private Row owned(long member,UUID id){
        return jdbc.query("SELECT * FROM identity_verification_request WHERE id=? AND member_id=? FOR UPDATE",this::map,id,member)
                .stream().findFirst().orElseThrow(()->error(ErrorCode.IDENTITY_VERIFICATION_NOT_FOUND));
    }
    private Row byApplication(UUID id){
        if(id==null)throw error(ErrorCode.INVALID_INPUT_VALUE);
        return jdbc.query("SELECT * FROM identity_verification_request WHERE application_id=? FOR UPDATE",this::map,id)
                .stream().findFirst().orElseThrow(()->error(ErrorCode.IDENTITY_VERIFICATION_NOT_FOUND));
    }
    private Row expire(Row row,Instant now){
        if(open(row) && !now.isBefore(row.expires())){terminal(row,"EXPIRED",now);return owned(row.member(),row.id());}return row;
    }
    private void terminal(Row row,String state,Instant now){
        jdbc.update("UPDATE identity_verification_request SET status=?,name_ciphertext=NULL,destroy_after=?,destroyed_at=COALESCE(destroyed_at,?) WHERE id=?",state,ts(now),ts(now),row.id());
    }
    private void erase(Row row,Instant now){jdbc.update("UPDATE identity_verification_request SET name_ciphertext=NULL,destroyed_at=COALESCE(destroyed_at,?) WHERE id=?",ts(now),row.id());}
    private void audit(AdminPrincipal a,UUID id,String action){
        jdbc.update("INSERT INTO identity_verification_access(request_id,admin_id,action,created_at) VALUES(?,?,?,?)",id,a.adminId(),action,ts(clock.instant()));
    }
    private static boolean open(Row r){return r.state().equals("PENDING")||r.state().equals("VERIFIED");}
    private static String reference(UUID id){return "f104-"+id;}
    private static String expectedCode(Row row){return "PORTONE_V2_"+row.mode().name();}
    private StartView startView(Row r){return new StartView(r.id(),reference(r.id()),settings.storeId(),settings.channelKey(),r.mode(),r.state(),r.expires());}
    private static StatusView view(Row r){return new StatusView(r.id(),r.state(),r.mode(),r.expires(),r.verified(),r.application()!=null);}
    private <T> T tx(Supplier<T> operation){return transaction.execute(s->operation.get());}
    private static void callerTransaction(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Residence identity binding requires caller transaction");}
    private static BusinessException error(ErrorCode code){return new BusinessException(code);}
    private static Timestamp ts(Instant i){return i==null?null:Timestamp.from(i);}
    private static Instant instant(ResultSet rs,String field)throws SQLException{var t=rs.getTimestamp(field);return t==null?null:t.toInstant();}
    private Row map(ResultSet rs,int n)throws SQLException{return new Row(rs.getObject("id",UUID.class),rs.getLong("member_id"),Mode.valueOf(rs.getString("mode")),
        rs.getString("status"),rs.getString("consent_version"),instant(rs,"created_at"),instant(rs,"expires_at"),instant(rs,"verified_at"),rs.getObject("application_id",UUID.class),
        rs.getString("name_ciphertext"),instant(rs,"destroy_after"),instant(rs,"decided_at"),instant(rs,"destroyed_at"));}
    private record Row(UUID id,long member,Mode mode,String state,String consent,Instant created,Instant expires,Instant verified,
                       UUID application,String encrypted,Instant destroyAfter,Instant decided,Instant destroyed){
        @Override public String toString(){return "IdentityRequest{status="+state+"}";}
    }
}
