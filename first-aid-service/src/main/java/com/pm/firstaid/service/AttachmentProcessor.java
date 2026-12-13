package com.pm.firstaid.service;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AttachmentProcessor {
  private static final long IMAGE_LIMIT = 5L * 1024 * 1024;
  private static final long VIDEO_LIMIT = 20L * 1024 * 1024;
  private static final int MAX_IMAGES = 4;
  private static final int MAX_PIXELS = 20_000_000;
  private static final int MAX_EDGE = 1280;
  private static final double MAX_VIDEO_SECONDS = 30.0;

  public List<ProcessedImage> process(List<MultipartFile> files) {
    List<ProcessedImage> images = new ArrayList<>();
    int videoCount = 0;
    int imageCount = 0;
    Path work = null;
    try {
      for (MultipartFile file : files) {
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (type.startsWith("image/")) {
          if (++imageCount > MAX_IMAGES) badRequest("Attach up to four images and one video.");
          if (file.getSize() > IMAGE_LIMIT) badRequest("Each image must be 5 MB or smaller.");
          byte[] bytes = file.getBytes();
          if (!isJpeg(bytes) && !isPng(bytes)) badRequest("Only valid JPEG or PNG images are accepted.");
          images.add(encodeImage(readImageLimited(new ByteArrayInputStream(bytes))));
        } else if (type.startsWith("video/")) {
          if (++videoCount > 1) badRequest("Attach at most one video.");
          if (file.getSize() > VIDEO_LIMIT) badRequest("Video must be 20 MB or smaller.");
          if (work == null) work = Files.createTempDirectory("first-aid-");
          Path source = work.resolve("upload.bin");
          file.transferTo(source);
          images.addAll(extractFrames(source, work));
        } else {
          badRequest("Only JPEG, PNG, or video attachments are accepted.");
        }
      }
      return images;
    } catch (IOException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not safely read that attachment.");
    } finally {
      if (work != null) removeTree(work);
    }
  }

  private List<ProcessedImage> extractFrames(Path video, Path work) throws IOException {
    String durationOutput = runProcess(List.of("ffprobe", "-protocol_whitelist", "file,pipe", "-v", "error", "-show_entries",
        "format=duration", "-of", "default=noprint_wrappers=1:nokey=1", video.toString()), Duration.ofSeconds(8));
    double seconds;
    try { seconds = Double.parseDouble(durationOutput.strip()); }
    catch (NumberFormatException e) { badRequest("The video could not be read. Use a standard video file."); return List.of(); }
    if (!Double.isFinite(seconds) || seconds <= 0 || seconds > MAX_VIDEO_SECONDS) {
      badRequest("Video must be 30 seconds or shorter.");
    }
    Path pattern = work.resolve("frame-%02d.jpg");
    runProcess(List.of("ffmpeg", "-nostdin", "-protocol_whitelist", "file,pipe", "-v", "error", "-i", video.toString(),
        "-vf", "fps=1/5,scale=1280:-2", "-frames:v", "5", "-q:v", "4", pattern.toString()), Duration.ofSeconds(15));
    List<ProcessedImage> frames = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      Path frame = work.resolve(String.format("frame-%02d.jpg", i));
      if (Files.exists(frame)) {
        try (var stream = Files.newInputStream(frame)) {
          frames.add(encodeImage(readImageLimited(stream)));
        }
      }
    }
    if (frames.isEmpty()) badRequest("No readable frames were found in the video.");
    return frames;
  }

  private String runProcess(List<String> command, Duration timeout) {
    Path processLog = null;
    try {
      processLog = Files.createTempFile("first-aid-process-", ".log");
      Process process = new ProcessBuilder(command).redirectErrorStream(true)
          .redirectOutput(processLog.toFile()).start();
      boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
      if (!finished) {
        process.destroyForcibly();
        badRequest("Video processing timed out.");
      }
      String output = Files.readString(processLog);
      if (output.length() > 4096) output = output.substring(0, 4096);
      if (process.exitValue() != 0) badRequest("Could not process the video. Check that it is a valid video file.");
      return output;
    } catch (IOException e) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
          "Video support needs local ffmpeg and ffprobe. Install ffmpeg, then restart the service.");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      badRequest("Video processing was interrupted.");
      return "";
    } finally {
      if (processLog != null) {
        try { Files.deleteIfExists(processLog); } catch (IOException ignored) { }
      }
    }
  }

  private boolean isJpeg(byte[] bytes) {
    return bytes.length >= 3 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xd8
        && (bytes[2] & 0xff) == 0xff;
  }

  private boolean isPng(byte[] bytes) {
    return bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 0x50
        && bytes[2] == 0x4e && bytes[3] == 0x47 && bytes[4] == 0x0d
        && bytes[5] == 0x0a && bytes[6] == 0x1a && bytes[7] == 0x0a;
  }

  private BufferedImage readImageLimited(java.io.InputStream input) throws IOException {
    try (ImageInputStream imageInput = ImageIO.createImageInputStream(input)) {
      if (imageInput == null) return null;
      var readers = ImageIO.getImageReaders(imageInput);
      if (!readers.hasNext()) return null;
      ImageReader reader = readers.next();
      try {
        reader.setInput(imageInput, true, true);
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
          badRequest("Image dimensions are too large.");
        }
        return reader.read(0);
      } finally {
        reader.dispose();
      }
    }
  }

  private ProcessedImage encodeImage(BufferedImage source) {
    if (source == null) badRequest("Image must be a valid JPEG or PNG.");
    if ((long) source.getWidth() * source.getHeight() > MAX_PIXELS) badRequest("Image dimensions are too large.");
    double scale = Math.min(1.0, (double) MAX_EDGE / Math.max(source.getWidth(), source.getHeight()));
    int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
    int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
    BufferedImage resized = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = resized.createGraphics();
    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    graphics.drawImage(source, 0, 0, width, height, null);
    graphics.dispose();
    try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      ImageIO.write(resized, "jpg", output);
      return new ProcessedImage(java.util.Base64.getEncoder().encodeToString(output.toByteArray()));
    } catch (IOException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not safely process the image.");
    }
  }

  private void removeTree(Path root) {
    try (var paths = Files.walk(root)) {
      paths.sorted(Comparator.reverseOrder()).forEach(path -> {
        try { Files.deleteIfExists(path); } catch (IOException ignored) { }
      });
    } catch (IOException ignored) { }
  }

  private void badRequest(String message) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }

  public record ProcessedImage(String base64) { }
}
