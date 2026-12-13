package com.pm.firstaid.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FirstAidChatService {
  private static final int MAX_TEXT = 4000;
  private static final int MAX_ATTACHMENTS = 5;
  private static final Map<String, String> LANGUAGES = Map.of(
      "en", "English", "hi", "Hindi", "mr", "Marathi", "es", "Spanish", "fr", "French");
  private static final List<String> RED_FLAGS = List.of(
      "not breathing", "stopped breathing", "can't breathe", "cannot breathe",
      "unconscious", "unresponsive", "severe bleeding", "bleeding heavily", "choking",
      "signs of stroke", "face drooping", "chest pain", "heart attack", "anaphylaxis",
      "allergic reaction and trouble breathing", "poisoning", "overdose", "seizure",
      "major burn", "burned badly");

  private final OllamaClient ollama;
  private final AttachmentProcessor attachmentsProcessor;
  private final ObjectMapper mapper;
  private final String provider;
  private final Semaphore capacity = new Semaphore(1);

  public FirstAidChatService(OllamaClient ollama, AttachmentProcessor attachmentsProcessor,
      ObjectMapper mapper, @Value("${first-aid.provider:ollama}") String provider) {
    this.ollama = ollama;
    this.attachmentsProcessor = attachmentsProcessor;
    this.mapper = mapper;
    this.provider = provider;
  }

  public ChatReply reply(String message, String history, String languageCode, List<MultipartFile> uploads) {
    List<MultipartFile> files = uploads == null ? List.of() : uploads.stream()
        .filter(file -> file != null && !file.isEmpty()).toList();
    String text = message == null ? "" : message.strip();
    if (text.length() > MAX_TEXT) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message is too long (max 4,000 characters).");
    }
    if (files.size() > MAX_ATTACHMENTS) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Attach up to four images and one video.");
    }
    if (text.isEmpty() && files.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a message or attach a file.");
    }
    String language = LANGUAGES.get(languageCode == null ? "en" : languageCode);
    if (language == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a supported language.");
    }
    if (!capacity.tryAcquire()) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
          "The assistant is busy. Please try again shortly.");
    }
    try {
      if (isEmergency(text)) {
        return new ChatReply("This may be an emergency. Call your local emergency number now. "
            + "Follow the dispatcher’s instructions and do not wait for this chat. If it is safe, "
            + "stay with the person and get help from someone nearby.", true, "emergency");
      }
      if (!"ollama".equalsIgnoreCase(provider)) {
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
            "External model support is not configured. The assistant is set up for local Ollama only.");
      }
      List<AttachmentProcessor.ProcessedImage> images = attachmentsProcessor.process(files);
      OllamaClient.ModelReply modelReply = ollama.chat(text, safeHistory(history), images, language);
      if (!modelReply.inFirstAidScope()) {
        return new ChatReply("I can help only with basic first-aid questions about an injury or sudden illness. "
            + "For other topics, please use an appropriate service.", false, "out_of_scope");
      }
      String answer = modelReply.answer();
      boolean urgent = isEmergency(answer);
      if (urgent) {
        answer = "This may be an emergency. Call your local emergency number now and follow the "
            + "dispatcher’s instructions. Do not wait for this chat.\n\n" + answer;
      }
      return new ChatReply(answer, urgent, urgent ? "emergency" : "general");
    } finally {
      capacity.release();
    }
  }

  public ModelStatus status() {
    if (!"ollama".equalsIgnoreCase(provider)) {
      return new ModelStatus(false, false, "external", "External provider is not configured.");
    }
    OllamaClient.ModelStatus status = ollama.status();
    String message = !status.ollamaAvailable() ? "Ollama is not responding. Start Ollama locally."
        : !status.modelAvailable() ? "Model is missing. Download it with: ollama pull " + status.model()
        : "Local model is ready.";
    return new ModelStatus(status.ollamaAvailable(), status.modelAvailable(), status.model(), message);
  }

  private boolean isEmergency(String text) {
    String normalized = text.toLowerCase(Locale.ROOT);
    return RED_FLAGS.stream().anyMatch(normalized::contains);
  }

  private List<Map<String, String>> safeHistory(String raw) {
    if (raw == null || raw.isBlank()) return List.of();
    try {
      JsonNode parsed = mapper.readTree(raw);
      if (!parsed.isArray() || parsed.size() > 8) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chat history is invalid or too long.");
      }
      List<Map<String, String>> messages = new ArrayList<>();
      for (JsonNode item : parsed) {
        if (!item.isObject()) continue;
        String role = item.path("role").asText();
        String content = item.path("content").asText("");
        if (("user".equals(role) || "assistant".equals(role)) && content.length() <= MAX_TEXT) {
          messages.add(Map.of("role", role, "content", content));
        }
      }
      return messages;
    } catch (IOException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chat history must be valid JSON.");
    }
  }

  public record ChatReply(String answer, boolean emergency, String category) {}
  public record ModelStatus(boolean ollamaAvailable, boolean modelAvailable, String model, String message) { }
}
