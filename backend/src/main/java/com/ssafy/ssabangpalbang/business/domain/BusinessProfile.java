package com.ssafy.ssabangpalbang.business.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Embeddable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BusinessProfile {
    @Enumerated(EnumType.STRING)
    @Column(name = "business_type", nullable = false, length = 30)
    private BusinessType businessType;

    // Nullable columns preserve historical V38 drafts; the admin API validates required fields.
    @Column(name = "business_name", length = 150)
    private String businessName;
    @Column(name = "business_registration_number", length = 10)
    private String businessRegistrationNumber;
    @Column(name = "contact_name", length = 100)
    private String contactName;
    @Column(name = "contact_phone", length = 30)
    private String contactPhone;
    @Column(name = "contact_email", length = 254)
    private String contactEmail;

    public BusinessProfile(BusinessType businessType, String businessName, String businessRegistrationNumber,
                           String contactName, String contactPhone, String contactEmail) {
        this.businessType = businessType;
        this.businessName = businessName;
        this.businessRegistrationNumber = businessRegistrationNumber;
        this.contactName = contactName;
        this.contactPhone = contactPhone;
        this.contactEmail = contactEmail;
    }
}
