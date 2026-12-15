package com.docqa.controller;

import com.docqa.service.AnswerCacheService;
import com.docqa.service.ChatSessionService;
import com.docqa.service.DocumentService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class AskController {

    private static final String RAG_INSTRUCTION = "回答时请遵守：优先根据提供的资料回答。如果资料里没有，就结合历史对话回答；如果还是没有，就明确说“资料中没有相关信息”，不要编造。\n\n";

    private final ChatClient chatClient;
    private final DocumentService documentService;
    private final ChatSessionService chatSessionService;
    private final AnswerCacheService answerCacheService;

    public AskController(ChatClient.Builder builder, DocumentService documentService, ChatSessionService chatSessionService, AnswerCacheService answerCacheService) {
        this.chatClient = builder.build();
        this.documentService = documentService;
        this.chatSessionService = chatSessionService;
        this.answerCacheService = answerCacheService;
    }

    @GetMapping("/ask")
    public String ask(@RequestParam String q,
                      @RequestParam(defaultValue = "default") String sessionId) {
        if (q == null || q.trim().isEmpty()) {
            return "问题不能为空";
        }

        String cached = answerCacheService.get(q);
        if (cached != null) {
            return cached;
        }

        List<String> chunks = documentService.search(q, 3);
        StringBuilder current = new StringBuilder(RAG_INSTRUCTION);
        if (!chunks.isEmpty()) {
            current.append("资料：\n").append(String.join("\n", chunks)).append("\n\n");
        }
        current.append("问题：").append(q);

        List<Message> history = chatSessionService.getMessages(sessionId);
        String answer = chatClient.prompt()
                .messages(history)
                .user(current.toString())
                .call()
                .content();

        chatSessionService.addExchange(sessionId, q, answer);
        answerCacheService.put(q, answer);
        return answer;
    }

    @GetMapping("/ask/clear")
    public String clear(@RequestParam(defaultValue = "default") String sessionId) {
        chatSessionService.clear(sessionId);
        return "会话已清空";
    }
}
