package com.hanb1ng.shop.ops;

import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SeoController {

  private static final CacheControl SHORT_CACHE = CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic();
  private static final List<String> STATIC_PATHS = List.of(
    "/",
    "/products",
    "/services",
    "/support",
    "/policies/terms",
    "/policies/privacy",
    "/policies/after-sales"
  );

  private final OpsMapper db;
  private final String baseUrl;

  SeoController(OpsMapper db, @Value("${shop.site.public-url:https://shop.hanb1ng.com}") String baseUrl) {
    this.db = db;
    this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
  }

  @GetMapping(value = "/robots.txt", produces = "text/plain;charset=UTF-8")
  public ResponseEntity<String> robots() {
    String body =
      "User-agent: *\n" +
      "Allow: /\n" +
      "Allow: /products\n" +
      "Allow: /services\n" +
      "Allow: /support\n" +
      "Disallow: /admin/\n" +
      "Disallow: /api/\n\n" +
      "Sitemap: " + baseUrl + "/sitemap.xml\n";
    return ResponseEntity.ok()
      .contentType(MediaType.parseMediaType("text/plain;charset=UTF-8"))
      .cacheControl(SHORT_CACHE)
      .body(body);
  }

  @GetMapping(value = "/sitemap.xml", produces = "application/xml;charset=UTF-8")
  public ResponseEntity<String> sitemap() {
    StringBuilder xml = new StringBuilder();
    xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    xml.append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
    for (String path : STATIC_PATHS) {
      String priority = "/".equals(path)
        ? "1.0"
        : ("/products".equals(path) || "/services".equals(path) ? "0.9" : "0.6");
      appendUrl(xml, baseUrl + path, priority);
    }
    for (String slug : db.listPublishedSlugs()) {
      appendUrl(xml, baseUrl + "/products/" + slug, "0.8");
    }
    xml.append("</urlset>\n");
    return ResponseEntity.ok()
      .contentType(MediaType.parseMediaType("application/xml;charset=UTF-8"))
      .cacheControl(SHORT_CACHE)
      .body(xml.toString());
  }

  private static void appendUrl(StringBuilder xml, String loc, String priority) {
    xml
      .append("  <url><loc>")
      .append(escapeXml(loc))
      .append("</loc><priority>")
      .append(priority)
      .append("</priority></url>\n");
  }

  private static String escapeXml(String s) {
    return s
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&apos;");
  }
}
