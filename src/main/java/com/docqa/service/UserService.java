package com.docqa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.docqa.mapper.UserMapper;
import com.docqa.model.User;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class UserService {

    private static final String TOKEN_PREFIX = "login:token:";
    private static final long TOKEN_TTL = 2;

    private final UserMapper userMapper;
    private final StringRedisTemplate redisTemplate;

    public UserService(UserMapper userMapper, StringRedisTemplate redisTemplate) {
        this.userMapper = userMapper;
        this.redisTemplate = redisTemplate;
    }

    public String login(String username, String password) {
        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (user == null || !password.equals(user.getPassword())) {
            return null;
        }
        String token = UUID.randomUUID().toString().replace("-", "");
        redisTemplate.opsForValue().set(TOKEN_PREFIX + token, user.getDept(), TOKEN_TTL, TimeUnit.HOURS);
        return token;
    }

    public String getDeptByToken(String token) {
        return redisTemplate.opsForValue().get(TOKEN_PREFIX + token);
    }
}
