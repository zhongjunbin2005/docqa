package com.docqa.service;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ChatSessionService {

    private final Map<String, List<Message>> sessions = new ConcurrentHashMap<>();

    public List<Message> getMessages(String sessionId) {
        return sessions.computeIfAbsent(sessionId, key -> new ArrayList<>());
    }

    public void addExchange(String sessionId, String question, String answer) {
        List<Message> messages = getMessages(sessionId);
        messages.add(new UserMessage(question));
        messages.add(new AssistantMessage(answer));
    }

    public void clear(String sessionId) {
        sessions.remove(sessionId);
    }
}
