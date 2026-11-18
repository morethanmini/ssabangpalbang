package com.ssafy.ssabangpalbang.billing;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;

/** Prevent Jackson's default floating-point-to-integer truncation for financial payloads. */
public final class BillingJsonNumbers {
    private BillingJsonNumbers() {}
    public static final class LongValue extends JsonDeserializer<Long> {
        @Override public Long deserialize(JsonParser p,DeserializationContext c)throws IOException {
            if(p.currentToken()!=JsonToken.VALUE_NUMBER_INT)c.reportInputMismatch(Long.class,"Expected a JSON integer");
            return p.getLongValue();
        }
    }
    public static final class IntValue extends JsonDeserializer<Integer> {
        @Override public Integer deserialize(JsonParser p,DeserializationContext c)throws IOException {
            if(p.currentToken()!=JsonToken.VALUE_NUMBER_INT)c.reportInputMismatch(Integer.class,"Expected a JSON integer");
            return p.getIntValue();
        }
    }
}
