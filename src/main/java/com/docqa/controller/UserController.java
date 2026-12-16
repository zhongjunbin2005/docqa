package com.docqa.controller;

import com.docqa.service.UserService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping("/user/login")
    public String login(@RequestParam String username, @RequestParam String password) {
        String token = userService.login(username, password);
        return token == null ? "登录失败" : token;
    }

    @PostMapping("/user/register")
    public String register(@RequestParam String username,
                           @RequestParam String password) {
        return userService.register(username, password) ? "注册成功" : "注册失败";
    }
}
