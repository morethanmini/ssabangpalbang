package com.ssafy.ssabangpalbang.loan.dto;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;

import java.io.IOException;

/**
 * 정수 필드에 소수(35.9)·문자열("35")이 들어오면 잘라 받지 않고 400으로 거부한다.
 * Jackson 기본 설정은 소수를 정수로 잘라 받으므로 이 요청 DTO의 정수 필드에만 적용한다.
 */
final class StrictIntegerDeserializers {

    private StrictIntegerDeserializers() {
    }

    static final class IntegerOnly extends StdDeserializer<Integer> {

        IntegerOnly() {
            super(Integer.class);
        }

        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT
                    || parser.getNumberType() != JsonParser.NumberType.INT) {
                return (Integer) context.handleUnexpectedToken(Integer.class, parser);
            }
            return parser.getIntValue();
        }
    }

    static final class LongOnly extends StdDeserializer<Long> {

        LongOnly() {
            super(Long.class);
        }

        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            JsonParser.NumberType type = parser.currentToken() == JsonToken.VALUE_NUMBER_INT ? parser.getNumberType() : null;
            if (type != JsonParser.NumberType.INT && type != JsonParser.NumberType.LONG) {
                return (Long) context.handleUnexpectedToken(Long.class, parser);
            }
            return parser.getLongValue();
        }
    }
}
