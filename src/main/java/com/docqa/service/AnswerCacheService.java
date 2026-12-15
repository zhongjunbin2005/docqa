package com.docqa.service;

import com.docqa.context.UserContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Service
public class AnswerCacheService {

    private static final String KEY_PREFIX = "kb:answer:";
    private static final long TTL_HOURS = 1;

    private final StringRedisTemplate redisTemplate;

    public AnswerCacheService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public String get(String question) {
        return redisTemplate.opsForValue().get(buildKey(question));
    }

    public void put(String question, String answer) {
        redisTemplate.opsForValue().set(buildKey(question), answer, TTL_HOURS, TimeUnit.HOURS);
    }

    private String buildKey(String question) {
        String dept = UserContext.get() == null ? "anonymous" : UserContext.get().getDept();
        return KEY_PREFIX + dept + ":" + question;
    }
}
