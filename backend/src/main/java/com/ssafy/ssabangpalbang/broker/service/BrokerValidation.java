package com.ssafy.ssabangpalbang.broker.service;

import com.ssafy.ssabangpalbang.broker.dto.*;
import com.ssafy.ssabangpalbang.global.error.*;
import java.time.Instant;
import java.util.Set;

final class BrokerValidation {
    private static final Set<String> SEOUL=Set.of("11","11110","11140","11170","11200","11215","11230","11260","11290","11305","11320","11350","11380","11410","11440","11470","11500","11530","11545","11560","11590","11620","11650","11680","11710","11740");
    private BrokerValidation() {}
    static void details(BrokerDetails d) {
        if(d==null)invalid();
        text(d.officeName(),150);text(d.address(),500);text(d.registrationNumber(),100);text(d.representativeName(),100);
        text(d.contactName(),100);text(d.contactPhone(),30);
        if(!d.contactPhone().matches("\\+?[0-9][0-9 ()-]{5,28}[0-9]") || d.serviceRegionCodes()==null || d.serviceRegionCodes().isEmpty()
                || d.serviceRegionCodes().size()>26 || d.serviceRegionCodes().stream().anyMatch(s->s==null||!SEOUL.contains(s)))invalid();
    }
    static void review(BrokerRequests.Review r,Instant now) {
        if(r==null||r.decision()==null||r.businessVersion()==null||r.businessVersion()<0||r.checkedAt()==null||r.checkedAt().isAfter(now)
                || r.validUntil()!=null&&(!r.validUntil().isAfter(now)||!r.validUntil().isAfter(r.checkedAt())))invalid();
        text(r.method(),200);text(r.reason(),500);
        if(r.evidenceReferences()==null||r.evidenceReferences().isEmpty()||r.evidenceReferences().size()>20)invalid();
        r.evidenceReferences().forEach(ref->text(ref,500));
        if(r.decision()==BrokerRequests.Decision.CONFIRM&&(r.checks()==null||!r.checks().allPassed()))invalid();
    }
    static void text(String s,int max) {if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(c->c<32||c==127))invalid();}
    static void invalid() {throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
