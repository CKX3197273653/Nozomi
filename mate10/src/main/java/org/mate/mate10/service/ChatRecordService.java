package org.mate.mate10.service;

import org.mate.mate10.entity.ChatRecord;

import java.util.List;
public interface ChatRecordService {
    String extractKeyword(String question,String answer);

    void saveChatRecord(Long chatId,Long userId,String question,String answer);

    List<ChatRecord> getChatMessages(Long chatId);

    void sendChatRecordToKafka(Long chatId,Long userId,String question,String answer);

}