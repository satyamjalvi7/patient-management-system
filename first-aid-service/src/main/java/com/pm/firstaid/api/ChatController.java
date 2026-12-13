package com.pm.firstaid.api;

import com.pm.firstaid.service.FirstAidChatService;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
public class ChatController {
  private final FirstAidChatService chatService;

  public ChatController(FirstAidChatService chatService) {
    this.chatService = chatService;
  }

  @GetMapping("/status")
  public FirstAidChatService.ModelStatus status() {
    return chatService.status();
  }

  @PostMapping(path = "/chat", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<FirstAidChatService.ChatReply> chat(
      @RequestParam(name = "message", required = false) String message,
      @RequestParam(name = "history", required = false) String history,
      @RequestParam(name = "language", required = false, defaultValue = "en") String language,
      @RequestParam(name = "attachments", required = false) List<MultipartFile> attachments) {
    return ResponseEntity.ok(chatService.reply(message, history, language, attachments));
  }
}
