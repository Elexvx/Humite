package com.elexvx.humite.articles;
import com.elexvx.humite.common.HumiteMessages;
import java.security.Principal;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController @Profile("api") @RequestMapping("/api/v1/articles")
// 文章 HTTP 适配层，把认证身份交给服务处理可见性、导入及私人阅读状态。
// HTTP adapter for articles; passes identity to the service for visibility, imports and private reading state.
public class ArticleController {
 private static final Logger log = LoggerFactory.getLogger(ArticleController.class);
 private final ArticleService service;
 private final HumiteMessages messages;
 private final ArticleNotesService articleNotes;

 public ArticleController(ArticleService service) {
  this(service, (HumiteMessages) null, null);
 }

 public ArticleController(ArticleService service, ObjectProvider<HumiteMessages> messagesProvider) {
  this(service, messagesProvider == null ? null : messagesProvider.getIfAvailable(), null);
 }

 @Autowired
 public ArticleController(ArticleService service,
                          ObjectProvider<HumiteMessages> messagesProvider,
                          ObjectProvider<ArticleNotesService> articleNotesProvider) {
  this(service,
          messagesProvider == null ? null : messagesProvider.getIfAvailable(),
          articleNotesProvider == null ? null : articleNotesProvider.getIfAvailable());
 }

 private ArticleController(ArticleService service, HumiteMessages messages, ArticleNotesService articleNotes) {
  this.service = service;
  this.messages = messages == null ? HumiteMessages.defaultInstance() : messages;
  this.articleNotes = articleNotes;
 }

 @GetMapping public Object list(Principal p){return service.list(p);}
 @GetMapping("/notes")
 public ResponseEntity<List<ArticleNotesService.ArticleNotes>> notes(Principal principal) {
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(articleNotes.notes(principal));
 }
 @PostMapping("/fetch") public Object fetch(@Valid @RequestBody Fetch input,Principal p){return service.fetch(input.url(),p);}
 @PostMapping("/fetch-stream") public void fetchStream(@Valid @RequestBody Fetch input,Principal p,jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
  Locale locale = messages.currentLocale();
  String prepared = service.prepareFetch(input.url(), p);
  streamNdjson(response, locale, "Article fetch stream failed", "FETCH_FAILED", "error.article.fetch_failed", writer -> {
   var draft = service.executeFetch(prepared, p, event -> writeNdjson(writer, event), locale);
   writeNdjson(writer, ArticleService.StreamEvent.result(draft, messages.get(locale, "article.stream.fetch_done")));
  });
 }
 @PostMapping("/batch-import") public Object batchImport(@Valid @RequestBody BatchImport input,Principal p){return service.batchImport(input.urls(),input.visibility(),input.tags(),p);}
 @PostMapping("/batch-import-stream") public void batchImportStream(@Valid @RequestBody BatchImport input,Principal p,jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
  Locale locale = messages.currentLocale();
  var prepared = service.prepareBatchImport(input.urls(), input.visibility(), input.tags(), p);
  streamNdjson(response, locale, "Article batch import stream failed", "BATCH_IMPORT_FAILED", "error.article.batch_import_failed", writer -> {
   var result = service.executeBatchImport(prepared, p, event -> writeNdjson(writer, event), locale);
   writeNdjson(writer, ArticleService.StreamEvent.batchResult(result, messages.get(locale, "article.stream.batch_done")));
  });
 }
 @FunctionalInterface
 private interface NdjsonStreamWork {
  void run(java.io.PrintWriter writer) throws Exception;
 }
 private void streamNdjson(jakarta.servlet.http.HttpServletResponse response, Locale locale,
                           String logPrefix, String fallbackCode, String fallbackMessageKey,
                           NdjsonStreamWork work) throws java.io.IOException {
  startNdjsonStream(response);
  var writer = response.getWriter();
  try {
   work.run(writer);
  } catch (com.elexvx.humite.common.ApiException error) {
   log.warn("{} status={} code={}", logPrefix, error.status().value(), error.code(), error);
   String detail = error.messageKey() != null
           ? messages.get(locale, error.messageKey(), error.messageArgs())
           : error.getMessage();
   writeNdjson(writer, ArticleService.StreamEvent.error(error.status().value(), error.code(), detail));
  } catch (Exception error) {
   log.error("{} unexpectedly", logPrefix, error);
   writeNdjson(writer, ArticleService.StreamEvent.error(500, fallbackCode, messages.get(locale, fallbackMessageKey)));
  }
 }
 private static void startNdjsonStream(jakarta.servlet.http.HttpServletResponse response) {
  response.setStatus(HttpStatus.OK.value());
  response.setContentType("application/x-ndjson;charset=UTF-8");
  response.setHeader("Cache-Control", "no-cache");
  response.setHeader("X-Accel-Buffering", "no");
 }
 private void writeNdjson(java.io.PrintWriter writer, ArticleService.StreamEvent event) {
  writer.write(service.serializeStreamEvent(event));
  writer.write('\n');
  writer.flush();
 }
 @GetMapping("/knowledge") public Object knowledge(Principal p){return service.knowledge(p);}
 @GetMapping("/{id}") public Object get(@PathVariable UUID id,Principal p){return service.get(id,p);}
 @PostMapping public Object create(@Valid @RequestBody ArticleService.Draft input,Principal p){return service.save(null,input,p);}
 @PutMapping("/{id}") public Object update(@PathVariable UUID id,@Valid @RequestBody ArticleService.Draft input,Principal p){return service.save(id,input,p);}
 @PostMapping("/prepare") @PreAuthorize("isAuthenticated()") public Prepared prepare(@Valid @RequestBody Prepare input,Principal p){return new Prepared(service.prepare(input.html(),input.sourceUrl(),p));}
 @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable UUID id,Principal p){service.delete(id,p);return ResponseEntity.noContent().build();}
 @GetMapping("/{id}/reading") public Object reading(@PathVariable UUID id,Principal p){return service.reading(id,p);}
 @PutMapping("/{id}/reading") public ResponseEntity<Void> reading(@PathVariable UUID id,@Valid @RequestBody Reading input,Principal p){service.reading(id,input.state(),input.revision(),p);return ResponseEntity.noContent().build();}
 @PostMapping("/{id}/knowledge") public ResponseEntity<Void> generate(@PathVariable UUID id,Principal p)throws Exception{service.generate(id,p);return ResponseEntity.noContent().build();}
 @GetMapping("/assets/{id}") public ResponseEntity<org.springframework.core.io.Resource> image(@PathVariable UUID id,Principal p)throws Exception{
  ArticleService.ArticleAsset asset = service.imageAsset(id, p);
  MediaType mediaType = asset != null && asset.mediaType() != null ? asset.mediaType() : MediaType.IMAGE_PNG;
  org.springframework.core.io.Resource resource = asset != null ? asset.resource() : service.image(id, p);
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(mediaType).header("X-Content-Type-Options","nosniff").body(resource);
 }
 public record Fetch(@NotBlank @Size(max=4096) String url){}
 public record BatchImport(@NotEmpty @Size(max=20) List<@NotBlank @Size(max=4096) String> urls,@NotNull String visibility,@NotNull @Size(max=1000) String tags){}
 public record Prepare(@NotNull @Size(max=30000000) String html,@NotNull @Size(max=4096) String sourceUrl){}
 public record Prepared(String html){}
 public record Reading(@NotNull @Size(max=1000000) String state,long revision){}
}
