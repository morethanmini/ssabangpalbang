package com.ssafy.ssabangpalbang.apartment.dto.response;

import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.apartment.domain.ApartmentTransaction;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record ApartmentDetailResponse(
        Long apartmentId,
        String name,
        String address,
        String districtCode,
        String districtName,
        String dongName,
        Double latitude,
        Double longitude,
        Integer householdCount,
        String completionYearMonth,
        String imageUrl,
        Integer parkingSpaceCount,
        BigDecimal parkingSpacesPerHousehold,
        ApartmentDetailLatestTransaction latestTransaction,
        boolean latestTransactionAvailable,
        Integer recruitingStudyCount,
        Integer completedReportCount,
        boolean favoritedByMe,
        TransactionDataStatus transactionDataStatus,
        Integer publishedReportCount
) {

    /** 실거래 자료 상태(BE-005)가 없던 기존 형태. {@code transactionDataStatus}는 null이다. */
    public ApartmentDetailResponse(
            Long apartmentId, String name, String address, String districtCode, String districtName,
            String dongName, Double latitude, Double longitude, Integer householdCount,
            String completionYearMonth, String imageUrl, Integer parkingSpaceCount,
            BigDecimal parkingSpacesPerHousehold, ApartmentDetailLatestTransaction latestTransaction,
            boolean latestTransactionAvailable, Integer recruitingStudyCount, Integer completedReportCount,
            boolean favoritedByMe
    ) {
        this(apartmentId, name, address, districtCode, districtName, dongName, latitude, longitude,
                householdCount, completionYearMonth, imageUrl, parkingSpaceCount, parkingSpacesPerHousehold,
                latestTransaction, latestTransactionAvailable, recruitingStudyCount, completedReportCount,
                favoritedByMe, null, 0);
    }

    public static ApartmentDetailResponse of(
            Apartment apartment,
            ApartmentTransaction latestTransaction,
            int recruitingStudyCount,
            int completedReportCount,
            boolean favoritedByMe
    ) {
        return of(
                apartment,
                latestTransaction,
                recruitingStudyCount,
                completedReportCount,
                favoritedByMe,
                null
        );
    }

    public static ApartmentDetailResponse of(
            Apartment apartment,
            ApartmentTransaction latestTransaction,
            int recruitingStudyCount,
            int completedReportCount,
            boolean favoritedByMe,
            String imageUrl
    ) {
        return of(
                apartment,
                latestTransaction,
                recruitingStudyCount,
                completedReportCount,
                favoritedByMe,
                imageUrl,
                null
        );
    }

    public static ApartmentDetailResponse of(
            Apartment apartment,
            ApartmentTransaction latestTransaction,
            int recruitingStudyCount,
            int completedReportCount,
            boolean favoritedByMe,
            String imageUrl,
            TransactionDataStatus transactionDataStatus
    ) {
        return of(
                apartment,
                latestTransaction,
                recruitingStudyCount,
                completedReportCount,
                favoritedByMe,
                imageUrl,
                transactionDataStatus,
                0
        );
    }

    public static ApartmentDetailResponse of(
            Apartment apartment,
            ApartmentTransaction latestTransaction,
            int recruitingStudyCount,
            int completedReportCount,
            boolean favoritedByMe,
            String imageUrl,
            TransactionDataStatus transactionDataStatus,
            int publishedReportCount
    ) {
        ApartmentDetailLatestTransaction transaction =
                latestTransaction == null
                        ? null
                        : ApartmentDetailLatestTransaction.from(latestTransaction);
        return new ApartmentDetailResponse(
                apartment.getId(),
                apartment.getName(),
                apartment.getAddress(),
                apartment.getDistrictCode(),
                apartment.getDistrictName(),
                apartment.getDongName(),
                apartment.getLatitude(),
                apartment.getLongitude(),
                apartment.getHouseholdCount(),
                apartment.getCompletionYearMonth(),
                imageUrl,
                apartment.getParkingSpaceCount(),
                parkingSpacesPerHousehold(apartment),
                transaction,
                transaction != null,
                recruitingStudyCount,
                completedReportCount,
                favoritedByMe,
                transactionDataStatus,
                publishedReportCount
        );
    }

    private static BigDecimal parkingSpacesPerHousehold(Apartment apartment) {
        Integer parkingSpaces = apartment.getParkingSpaceCount();
        Integer households = apartment.getHouseholdCount();
        if (parkingSpaces == null || households == null || households == 0) {
            return null;
        }
        return BigDecimal.valueOf(parkingSpaces)
                .divide(BigDecimal.valueOf(households), 2, RoundingMode.HALF_UP);
    }
}
