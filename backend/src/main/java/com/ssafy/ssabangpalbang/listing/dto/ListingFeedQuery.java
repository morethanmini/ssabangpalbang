package com.ssafy.ssabangpalbang.listing.dto;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Set;

/** Flat GET binding. Invalid/ambiguous contexts are errors, not successful empty search results. */
public record ListingFeedQuery(String placement,Long apartmentId,Double west,Double south,Double east,Double north,
        String tradeType,String minSaleWon,String maxSaleWon,String minDepositWon,String maxDepositWon,
        String minMonthlyRentWon,String maxMonthlyRentWon,String minAreaM2,String maxAreaM2,Long beforeId,Integer size) {
    public ListingFeedContext normalize() {
        if(placement==null||!Set.of("MAP","LIST","DETAIL","FAVORITES").contains(placement)
                ||beforeId!=null&&beforeId<=0||size!=null&&(size<1||size>100))invalid();
        ListingFeedContext.Bounds bounds=null;
        boolean hasBounds=west!=null||south!=null||east!=null||north!=null;
        switch(placement) {
            case "MAP","LIST"->{
                if(apartmentId!=null||!coordinate(west,180)||!coordinate(east,180)||!coordinate(south,90)
                        ||!coordinate(north,90)||west>=east||south>=north)invalid();
                bounds=new ListingFeedContext.Bounds(west,south,east,north);
            }
            case "DETAIL"->{if(apartmentId==null||apartmentId<=0||hasBounds)invalid();}
            case "FAVORITES"->{if(apartmentId!=null||hasBounds)invalid();}
            default->invalid();
        }
        String type=absent(tradeType);
        if(type!=null&&!Set.of("SALE","JEONSE","MONTHLY_RENT").contains(type))invalid();
        String minSale=money(minSaleWon),maxSale=money(maxSaleWon),minDeposit=money(minDepositWon),maxDeposit=money(maxDepositWon),
                minRent=money(minMonthlyRentWon),maxRent=money(maxMonthlyRentWon),minArea=area(minAreaM2),maxArea=area(maxAreaM2);
        if((minSale!=null||maxSale!=null)&&!"SALE".equals(type)
                ||(minDeposit!=null||maxDeposit!=null)&&!"JEONSE".equals(type)&&!"MONTHLY_RENT".equals(type)
                ||(minRent!=null||maxRent!=null)&&!"MONTHLY_RENT".equals(type))invalid();
        range(minSale,maxSale);range(minDeposit,maxDeposit);range(minRent,maxRent);range(minArea,maxArea);
        return new ListingFeedContext(placement,apartmentId,bounds,new ListingFeedContext.Filters(type,minSale,maxSale,minDeposit,maxDeposit,minRent,maxRent,minArea,maxArea));
    }
    private static boolean coordinate(Double n,int limit) {return n!=null&&Double.isFinite(n)&&n>=-limit&&n<=limit;}
    private static String absent(String s) {return s==null||s.isEmpty()?null:s;}
    private static String money(String raw) {
        String s=absent(raw);if(s==null)return null;
        if(!s.matches("0|[1-9][0-9]{0,17}"))invalid();
        return new BigInteger(s).toString();
    }
    private static String area(String raw) {
        String s=absent(raw);if(s==null)return null;
        if(!s.matches("(?:0|[1-9][0-9]{0,9})(?:\\.[0-9]{1,2})?"))invalid();
        BigDecimal n=new BigDecimal(s).stripTrailingZeros();
        if(n.signum()<=0||n.precision()-Math.min(0,n.scale())>10)invalid();
        return n.toPlainString();
    }
    private static void range(String min,String max) {if(min!=null&&max!=null&&new BigDecimal(min).compareTo(new BigDecimal(max))>0)invalid();}
    private static void invalid() {throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
