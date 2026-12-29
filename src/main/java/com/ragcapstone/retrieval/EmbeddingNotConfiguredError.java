package com.ragcapstone.retrieval;

import com.ragcapstone.error.AppError;
import org.springframework.http.HttpStatus;

/** There is no embedding model, because the MCP server was started without a Gemini key. */
public class EmbeddingNotConfiguredError extends AppError {

  public EmbeddingNotConfiguredError() {
    super("GEMINI_API_KEY is not set for the MCP server.");
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.SERVICE_UNAVAILABLE;
  }

  @Override
  public String code() {
    return "EMBEDDING_NOT_CONFIGURED";
  }
}
