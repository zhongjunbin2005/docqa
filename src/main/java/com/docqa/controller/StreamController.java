package com.docqa.controller;

import com.docqa.model.SearchHit;
import com.docqa.service.ChatSessionService;
import com.docqa.service.DocumentService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.List;

@RestController
public class StreamController {

    private static final String RAG_INSTRUCTION = "回答时请遵守：优先根据提供的资料回答。如果资料里没有，就结合历史对话回答；如果还是没有，就明确说“资料中没有相关信息”，不要编造。\n\n";

    private final ChatClient chatClient;
    private final DocumentService documentService;
    private final ChatSessionService chatSessionService;

    public StreamController(ChatClient.Builder builder, DocumentService documentService, ChatSessionService chatSessionService) {
        this.chatClient = builder.build();
        this.documentService = documentService;
        this.chatSessionService = chatSessionService;
    }

    @GetMapping(value = "/ask/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> askStream(@RequestParam String q,
                                  @RequestParam(defaultValue = "default") String sessionId) {
        if (q == null || q.trim().isEmpty()) {
            return Flux.just("问题不能为空");
        }

        List<SearchHit> hits = documentService.searchHits(q, 3);
        StringBuilder current = new StringBuilder(RAG_INSTRUCTION);
        if (!hits.isEmpty()) {
            current.append("资料：\n");
            for (SearchHit hit : hits) {
                current.append(hit.getContent()).append("\n");
            }
            current.append("\n");
        }
        current.append("问题：").append(q);

        List<Message> history = chatSessionService.getMessages(sessionId);
        StringBuilder fullAnswer = new StringBuilder();
        String sources = AskController.buildSources(hits);

        return chatClient.prompt()
                .messages(history)
                .user(current.toString())
                .stream()
                .content()
                .concatWith(Flux.just(sources))
                .doOnNext(fullAnswer::append)
                .doOnComplete(() -> chatSessionService.addExchange(sessionId, q, fullAnswer.toString()));
    }
}
