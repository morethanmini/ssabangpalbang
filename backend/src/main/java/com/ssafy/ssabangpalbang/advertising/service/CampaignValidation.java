package com.ssafy.ssabangpalbang.advertising.service;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignType;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Set;

public final class CampaignValidation {
    private static final Set<String> SEOUL=Set.of("11","11110","11140","11170","11200","11215","11230",
            "11260","11290","11305","11320","11350","11380","11410","11440","11470","11500",
            "11530","11545","11560","11590","11620","11650","11680","11710","11740");
    private CampaignValidation() {}

    public static void validateDraft(CampaignDetails d) {
        if (d==null) invalid();
        text(d.siteName(),150); text(d.address(),500); text(d.title(),150); text(d.description(),2000);
        text(d.publicContact(),30); text(d.landingUrl(),2000);
        coordinate(d.latitude(),90); coordinate(d.longitude(),180);
        if (d.regionCode()!=null && !SEOUL.contains(d.regionCode())) invalid();
        if (d.placements().stream().anyMatch(java.util.Objects::isNull)) invalid();
        if (d.landingUrl()!=null) validateUrl(d.landingUrl());
        if (d.publicContact()!=null && !d.publicContact().matches("\\+?[0-9][0-9 ()-]{5,28}[0-9]")) invalid();
        amount(d.budgetWon());
        interval(d.startsAt(),d.endsAt());
        if (d.supply()!=null) {
            var s=d.supply();
            if (s.totalUnits()!=null && s.totalUnits()<1 || s.availableUnits()!=null && s.availableUnits()<0
                    || s.totalUnits()!=null && s.availableUnits()!=null && s.availableUnits()>s.totalUnits()) invalid();
            text(s.source(),500);
        }
        if (d.price()!=null) {
            var p=d.price(); amount(p.minWon()); amount(p.maxWon());
            if (p.minWon()!=null && p.maxWon()!=null && p.minWon().compareTo(p.maxWon())>0) invalid();
            text(p.basis(),200); text(p.source(),500);
        }
        if (d.material()!=null) { text(d.material().reference(),500); text(d.material().rightsEvidence(),500); }
        if (d.contract()!=null) {
            text(d.contract().reference(),500); text(d.contract().version(),100);
            interval(d.contract().startsAt(),d.contract().endsAt());
        }
    }

    public static void validateSubmission(CampaignDetails d,Instant now) {
        validateDraft(d);
        if (d.type()==null || d.siteName()==null || d.address()==null || d.latitude()==null || d.longitude()==null
                || d.regionCode()==null || d.placements().isEmpty() || d.title()==null || d.description()==null
                || d.landingUrl()==null || d.publicContact()==null || d.startsAt()==null || d.endsAt()==null
                || !d.endsAt().isAfter(now)) invalid();
        var s=d.supply(); var p=d.price(); var m=d.material(); var c=d.contract();
        if (s==null || s.totalUnits()==null || s.asOf()==null || s.source()==null
                || d.type()==CampaignType.UNSOLD && (s.availableUnits()==null || s.availableUnits()==0)
                || p==null || p.minWon()==null || p.maxWon()==null || p.basis()==null || p.asOf()==null || p.source()==null
                || m==null || m.reference()==null || m.rightsEvidence()==null
                || c==null || c.reference()==null || c.version()==null || c.startsAt()==null || c.endsAt()==null) invalid();
        LocalDate today=now.atZone(ZoneId.of("Asia/Seoul")).toLocalDate();
        if (s.asOf().isAfter(today) || p.asOf().isAfter(today)
                || d.startsAt().isBefore(c.startsAt()) || d.endsAt().isAfter(c.endsAt())) invalid();
    }

    private static void validateUrl(String value) {
        try {
            URI uri=URI.create(value);
            String host=uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo()!=null
                    || uri.getPort()!=-1 && uri.getPort()!=443 || host==null) invalid();
            host=host.toLowerCase(Locale.ROOT);
            // Official advertising links use a DNS name. Reject IP literals/numeric aliases without any DNS lookup.
            if (!host.matches("(?=.{1,253}$)[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*\\.[a-z]{2,63}")
                    || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")
                    || host.endsWith(".localdomain") || host.endsWith(".home.arpa")) invalid();
        } catch (IllegalArgumentException exception) { invalid(); }
    }
    private static void text(String value,int max) {
        if (value!=null && (value.length()>max || value.codePoints().anyMatch(c -> c<32 || c==127))) invalid();
    }
    private static void coordinate(Double value,double max) {
        if (value!=null && (!Double.isFinite(value) || value < -max || value > max)) invalid();
    }
    private static void amount(BigDecimal value) {
        if (value!=null && (value.signum()<0 || value.scale()>0 || value.precision()-value.scale()>18)) invalid();
    }
    private static void interval(Instant start,Instant end) {
        if (start!=null && end!=null && !start.isBefore(end)) invalid();
    }
    private static void invalid() { throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE); }
}
