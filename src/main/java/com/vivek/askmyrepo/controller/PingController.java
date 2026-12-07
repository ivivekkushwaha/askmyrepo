package com.vivek.askmyrepo.controller;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PingController {
    private final ChatClient chat;

    PingController(ChatClient.Builder builder) {
        this.chat = builder.build();
    }

    @GetMapping("/ping")
    String ping() {
        return chat.prompt().user("Say hello in one line").call().content();
    }
}