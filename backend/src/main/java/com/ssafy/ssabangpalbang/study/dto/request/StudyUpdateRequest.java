package com.ssafy.ssabangpalbang.study.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record StudyUpdateRequest(
        @Pattern(regexp = "(?s).*\\S.*", message = "스터디 제목은 공백일 수 없습니다.")
        @Size(max = 200)
        String title,

        @Pattern(regexp = "(?s).*\\S.*", message = "스터디 목표는 공백일 수 없습니다.")
        @Size(max = 300)
        String goal,

        @Size(max = 1000)
        String intro,

        @Min(value = 1, message = "최대 참여 인원은 1명 이상이어야 합니다.")
        @Max(value = 20, message = "최대 참여 인원은 20명 이하여야 합니다.")
        Integer capacity
) {
    public StudyUpdateRequest {
        if (title != null) {
            title = title.strip();
        }
        if (goal != null) {
            goal = goal.strip();
        }
        if (intro != null) {
            intro = intro.strip();
        }
    }
}
