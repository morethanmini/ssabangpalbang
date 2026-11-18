package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.listing.dto.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.Set;

final class ListingValidation {
    static final Set<String> DISTRICTS=Set.of("11110","11140","11170","11200","11215","11230","11260","11290","11305","11320","11350","11380","11410","11440","11470","11500","11530","11545","11560","11590","11620","11650","11680","11710","11740");
    private ListingValidation() {}
    static void details(ListingDetails d,Instant now,boolean complete) {
        if(d==null||d.apartmentId()==null||d.apartmentId()<=0||d.content()==null)invalid();
        var c=d.content();text(c.title(),150);optional(c.floorDescription(),50,false);optional(c.moveInDescription(),200,false);
        optional(c.sourceEvidence(),500,false);optional(c.advertisingInformation(),2000,true);optional(c.publicContact(),30,false);
        if(c.exclusiveArea()!=null&&(c.exclusiveArea().signum()<=0||c.exclusiveArea().scale()>2||c.exclusiveArea().precision()-Math.min(0,c.exclusiveArea().scale())>10))invalid();
        if(c.publicContact()!=null&&!c.publicContact().matches("\\+?[0-9][0-9 ()-]{5,28}[0-9]"))invalid();
        if(c.confirmedOn()!=null&&c.confirmedOn().isAfter(now.atZone(ZoneId.of("Asia/Seoul")).toLocalDate()))invalid();
        if(c.photos().size()>20)invalid();for(var p:c.photos()){if(p==null)invalid();text(p.materialReference(),500);text(p.rightsEvidence(),500);}
        price(c.tradeType(),c.price());
        if(complete&&(c.tradeType()==null||c.exclusiveArea()==null||c.floorDescription()==null||c.moveInDescription()==null||c.price()==null
                ||c.confirmedOn()==null||c.publicContact()==null||c.photos().isEmpty()||c.sourceEvidence()==null||c.advertisingInformation()==null))invalid();
    }
    private static void price(ListingContent.TradeType type,ListingContent.Price p) {
        if(p==null)return;if(type==null)invalid();amount(p.saleWon());amount(p.depositWon());amount(p.monthlyRentWon());
        switch(type) {
            case SALE->{if(!positive(p.saleWon())||p.depositWon()!=null||p.monthlyRentWon()!=null)invalid();}
            case JEONSE->{if(!positive(p.depositWon())||p.saleWon()!=null||p.monthlyRentWon()!=null)invalid();}
            case MONTHLY_RENT->{if(p.depositWon()==null||!positive(p.monthlyRentWon())||p.saleWon()!=null)invalid();}
        }
    }
    private static boolean positive(BigDecimal n) {return n!=null&&n.signum()>0;}
    private static void amount(BigDecimal n) {if(n!=null&&(n.signum()<0||n.scale()>0||n.precision()-n.scale()>18))invalid();}
    static void review(ListingRequests.Review r) {
        if(r==null||r.decision()==null||r.businessVersion()==null||r.businessVersion()<0||r.officeVersion()==null||r.officeVersion()<0
                ||r.apartmentFingerprint()==null||!r.apartmentFingerprint().matches("[0-9a-f]{64}")||r.evidenceReferences()==null
                ||r.evidenceReferences().isEmpty()||r.evidenceReferences().size()>20)invalid();
        text(r.reason(),500);r.evidenceReferences().forEach(ref->text(ref,500));
        if(r.decision()==ListingRequests.Decision.APPROVE&&(r.checks()==null||!r.checks().allPassed()))invalid();
    }
    static void lifecycle(ListingRequests.Lifecycle r,Instant now) {
        if(r==null||r.version()==null||r.version()<0||r.action()==null)invalid();text(r.reason(),500);
        var a=r.action();
        boolean proof=a==ListingLifecycle.Action.COMPLETE||a==ListingLifecycle.Action.RECONFIRM||a==ListingLifecycle.Action.RESTORE;
        if(proof&&(r.evidenceReference()==null||!r.evidenceReference().matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,99}"))
            ||!proof&&r.evidenceReference()!=null)invalid();
        if(r.confirmationDueAt()!=null&&(a!=ListingLifecycle.Action.SET_DEADLINES&&a!=ListingLifecycle.Action.REQUEST_CONFIRMATION&&a!=ListingLifecycle.Action.RECONFIRM
            ||!r.confirmationDueAt().isAfter(now)))invalid();
        if(r.expiresAt()!=null&&(a!=ListingLifecycle.Action.SET_DEADLINES&&a!=ListingLifecycle.Action.RECONFIRM||!r.expiresAt().isAfter(now)))invalid();
        if(a==ListingLifecycle.Action.SET_DEADLINES&&r.confirmationDueAt()==null&&r.expiresAt()==null
            ||a==ListingLifecycle.Action.REQUEST_CONFIRMATION&&r.confirmationDueAt()==null)invalid();
        if(a==ListingLifecycle.Action.RECONFIRM) {
            if(r.confirmedOn()==null||r.confirmedOn().isAfter(now.atZone(ZoneId.of("Asia/Seoul")).toLocalDate()))invalid();
        } else if(r.confirmedOn()!=null)invalid();
    }
    static void text(String s,int max) {validateText(s,max,false);}
    private static void optional(String s,int max,boolean multiline) {if(s!=null)validateText(s,max,multiline);}
    private static void validateText(String s,int max,boolean multiline) {
        if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(c->c==127||c<32&&(!multiline||c!='\n'&&c!='\r'&&c!='\t')))invalid();
    }
    static void invalid() {throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
