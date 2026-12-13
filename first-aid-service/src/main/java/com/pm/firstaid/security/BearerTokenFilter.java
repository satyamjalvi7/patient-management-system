package com.pm.firstaid.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class BearerTokenFilter extends OncePerRequestFilter {
  private final RestClient restClient;
  private final String validateUrl;

  public BearerTokenFilter(RestClient restClient,
      @Value("${auth.service.url:http://localhost:4005}") String authUrl) {
    this.restClient = restClient;
    this.validateUrl = authUrl.replaceAll("/+$", "") + "/validate";
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getServletPath();
    return !"/chat".equals(path) && !"/status".equals(path);
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain chain) throws ServletException, IOException {
    String token = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (token == null || !token.startsWith("Bearer ") || token.length() < 10) {
      response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Sign in to use the assistant.");
      return;
    }
    try {
      restClient.get().uri(validateUrl).header(HttpHeaders.AUTHORIZATION, token)
          .retrieve().toBodilessEntity();
    } catch (RestClientResponseException e) {
      response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Session is invalid or expired.");
      return;
    } catch (ResourceAccessException e) {
      response.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE,
          "Authentication service is unavailable.");
      return;
    }
    chain.doFilter(request, response);
  }
}
