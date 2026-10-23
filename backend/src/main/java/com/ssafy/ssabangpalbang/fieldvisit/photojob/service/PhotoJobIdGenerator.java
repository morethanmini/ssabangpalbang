package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class PhotoJobIdGenerator {

    public String generate() {
        return "pjob-" + UUID.randomUUID();
    }
}
