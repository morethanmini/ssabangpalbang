package com.ssafy.ssabangpalbang.partner.service;

import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.global.error.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.Set;

final class PartnerValidation {
    private static final Set<String> SEOUL=Set.of("11","11110","11140","11170","11200","11215","11230","11260","11290","11305","11320","11350","11380","11410","11440","11470","11500","11530","11545","11560","11590","11620","11650","11680","11710","11740");
    private PartnerValidation() {}
    static boolean typeAllowed(BusinessType t) {return t==BusinessType.MOVING_PARTNER||t==BusinessType.INTERIOR_PARTNER;}
    static void filters(BusinessType t,String region) {if(t!=null&&!typeAllowed(t)||region!=null&&!SEOUL.contains(region))invalid();}
    static void details(PartnerDetails d,Instant now) {
        if(d==null||!typeAllowed(d.serviceType())||d.serviceRegionCodes()==null||d.serviceRegionCodes().isEmpty()
                ||d.serviceRegionCodes().size()>26||d.serviceRegionCodes().stream().anyMatch(r->r==null||!SEOUL.contains(r))||d.content()==null)invalid();
        var c=d.content();text(c.displayName(),150);multiline(c.introduction(),2000);text(c.publicContact(),30);
        if(!c.publicContact().matches("\\+?[0-9][0-9 ()-]{5,28}[0-9]")||c.workCases().size()>20)invalid();
        for(var w:c.workCases()) {if(w==null)invalid();text(w.title(),150);multiline(w.description(),1000);text(w.materialReference(),500);text(w.rightsEvidence(),500);}
        var p=c.priceGuidance();if(p.mode()==null)invalid();amount(p.minWon());amount(p.maxWon());
        if(p.mode()==PartnerContent.PriceMode.UNKNOWN) {
            if(p.minWon()!=null||p.maxWon()!=null||p.basis()!=null||p.asOf()!=null||p.source()!=null)invalid();
        } else {
            if(p.minWon()==null||p.asOf()==null||p.asOf().isAfter(now.atZone(ZoneId.of("Asia/Seoul")).toLocalDate())
                    ||p.mode()==PartnerContent.PriceMode.FROM&&p.maxWon()!=null
                    ||p.mode()==PartnerContent.PriceMode.RANGE&&(p.maxWon()==null||p.minWon().compareTo(p.maxWon())>0))invalid();
            text(p.basis(),200);text(p.source(),500);
        }
        var contract=c.contract();if(contract!=null) {
            if(contract.reference()!=null)text(contract.reference(),500);if(contract.version()!=null)text(contract.version(),100);
            if(contract.startsAt()!=null&&contract.endsAt()!=null&&!contract.startsAt().isBefore(contract.endsAt()))invalid();
        }
    }
    static void submission(PartnerDetails d,Instant now) {
        details(d,now);var c=d.content().contract();
        if(c==null||c.reference()==null||c.version()==null||c.startsAt()==null||c.endsAt()==null||!c.endsAt().isAfter(now))invalid();
    }
    static void review(PartnerRequests.Review r) {
        if(r==null||r.decision()==null||r.businessVersion()==null||r.businessVersion()<0||r.evidenceReferences()==null
                ||r.evidenceReferences().isEmpty()||r.evidenceReferences().size()>20)invalid();
        text(r.reason(),500);r.evidenceReferences().forEach(ref->text(ref,500));
        if(r.decision()==PartnerRequests.Decision.APPROVE&&(r.checks()==null||!r.checks().allPassed()))invalid();
    }
    static void text(String s,int max) {validateText(s,max,false);}
    private static void multiline(String s,int max) {validateText(s,max,true);}
    private static void validateText(String s,int max,boolean multiline) {
        if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(c->c==127||c<32&&(!multiline||c!='\n'&&c!='\r'&&c!='\t')))invalid();
    }
    private static void amount(BigDecimal n) {if(n!=null&&(n.signum()<0||n.scale()>0||n.precision()-n.scale()>18))invalid();}
    static void invalid() {throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
