package com.ssafy.ssabangpalbang.metrics;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
public enum MetricResponseCode implements ResponseCode {
    METRICS_SUCCESS;
    public String getCode(){return name();}
    public String getMessage(){return "지표 요청을 처리했습니다.";}
}
