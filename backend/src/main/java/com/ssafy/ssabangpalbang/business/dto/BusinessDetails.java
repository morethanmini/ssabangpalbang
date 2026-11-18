package com.ssafy.ssabangpalbang.business.dto;

import com.ssafy.ssabangpalbang.business.domain.BusinessProfile;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record BusinessDetails(
        @NotNull BusinessType businessType,
        @NotBlank @Size(max = 150) String businessName,
        @Pattern(regexp = "[0-9]{10}") String businessRegistrationNumber,
        @NotBlank @Size(max = 100) String contactName,
        @NotBlank @Size(max = 30) @Pattern(regexp = "\\+?[0-9][0-9 ()-]{5,28}[0-9]") String contactPhone,
        @Email @Size(max = 254) String contactEmail
) {
    public BusinessDetails {
        businessName = normalize(businessName);
        businessRegistrationNumber = normalize(businessRegistrationNumber);
        contactName = normalize(contactName);
        contactPhone = normalize(contactPhone);
        contactEmail = normalize(contactEmail);
    }

    public BusinessProfile toProfile() {
        return new BusinessProfile(businessType, businessName, businessRegistrationNumber,
                contactName, contactPhone, contactEmail);
    }

    public static BusinessDetails from(BusinessProfile profile) {
        return new BusinessDetails(profile.getBusinessType(), profile.getBusinessName(),
                profile.getBusinessRegistrationNumber(), profile.getContactName(),
                profile.getContactPhone(), profile.getContactEmail());
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
