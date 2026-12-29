package com.ragcapstone.ingestion.loading;

import java.io.InputStream;
import org.apache.tika.extractor.EmbeddedDocumentExtractor;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.xml.sax.ContentHandler;

/** The Tika parser, its per-parse settings, and the bounded pool parses run on. */
@Configuration(proxyBeanMethods = false)
class TikaParserConfig {

  private static final int PARSE_THREADS = 2;
  private static final int PARSE_QUEUE_CAPACITY = 8;

  @Bean
  AutoDetectParser tikaParser() {
    return new AutoDetectParser();
  }

  @Bean(name = "tikaParseExecutor")
  ThreadPoolTaskExecutor tikaParseExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(PARSE_THREADS);
    executor.setMaxPoolSize(PARSE_THREADS);
    executor.setQueueCapacity(PARSE_QUEUE_CAPACITY);
    executor.setDaemon(true);
    executor.setThreadNamePrefix("tika-parse-");
    return executor;
  }

  /** Settings for one parse: no OCR, no inline images, embedded documents skipped. */
  static ParseContext newParseContext() {
    PDFParserConfig pdf = new PDFParserConfig();
    pdf.setOcrStrategy(PDFParserConfig.OCR_STRATEGY.NO_OCR);
    pdf.setExtractInlineImages(false);
    ParseContext context = new ParseContext();
    context.set(PDFParserConfig.class, pdf);
    context.set(EmbeddedDocumentExtractor.class, new SkipEmbedded());
    return context;
  }

  private static final class SkipEmbedded implements EmbeddedDocumentExtractor {

    @Override
    public boolean shouldParseEmbedded(Metadata metadata) {
      return false;
    }

    @Override
    public void parseEmbedded(
        InputStream stream, ContentHandler handler, Metadata metadata, boolean outputHtml) {
      // Embedded files are ignored on purpose.
    }
  }
}
