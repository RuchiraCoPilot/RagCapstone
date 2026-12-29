package com.ragcapstone.ingest;

import com.ragcapstone.error.ErrorResponse.FieldIssue;
import com.ragcapstone.error.ErrorResponse.Meta;
import com.ragcapstone.error.ValidationError;
import com.ragcapstone.ingest.IngestDtos.IngestResponse;
import com.ragcapstone.ingestion.DocumentSource;
import com.ragcapstone.web.ApiResponse;
import com.ragcapstone.web.RequestIdFilter;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

/** HTTP only: checks the single {@code file} part, calls the service, wraps the result. */
@RestController
@Profile("!mcp")
public class IngestController {

  private static final String PART = "file";

  private final IngestService service;

  public IngestController(IngestService service) {
    this.service = service;
  }

  @PostMapping(path = "/api/ingest", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<ApiResponse<IngestResponse>> ingest(MultipartHttpServletRequest request) {
    MultipartFile file = singleFile(request);
    String name = UploadedFileName.normalize(file.getOriginalFilename());
    String requestId = MDC.get(RequestIdFilter.MDC_KEY);
    IngestResult result = service.ingest(new DocumentSource(name, file.getResource()), requestId);
    HttpStatus status = result.replaced() ? HttpStatus.OK : HttpStatus.CREATED;
    return ResponseEntity.status(status)
        .body(new ApiResponse<>(IngestResponse.from(result), new Meta(requestId)));
  }

  private static MultipartFile singleFile(MultipartHttpServletRequest request) {
    List<MultipartFile> files =
        request.getFileMap().isEmpty()
            ? List.of()
            : request.getMultiFileMap().values().stream().flatMap(List::stream).toList();
    boolean onlyOnePart =
        files.size() == 1
            && request.getFileMap().containsKey(PART)
            && request.getParameterMap().isEmpty();
    if (!onlyOnePart) {
      throw invalid("Send exactly one file in a multipart part named 'file', and nothing else.");
    }
    if (files.get(0).isEmpty()) {
      throw invalid("The file is empty.");
    }
    return files.get(0);
  }

  private static ValidationError invalid(String issue) {
    return new ValidationError("The upload is not valid.", List.of(new FieldIssue(PART, issue)));
  }
}
