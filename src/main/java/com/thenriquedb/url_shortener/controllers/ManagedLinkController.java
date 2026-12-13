package com.thenriquedb.url_shortener.controllers;

import com.thenriquedb.url_shortener.services.ManagedLinkService;
import com.thenriquedb.url_shortener.shared.schemas.ManagedLink;
import com.thenriquedb.url_shortener.shared.schemas.ManagedLink.Routes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class ManagedLinkController {
    private static final String OWNER = "linklite_owner";
    private static final String ID = "/{id:[0-9a-f]{16}}";
    private final ManagedLinkService links;

    // Only the original browser receives the random editing credential.
    private String owner(HttpServletRequest request, HttpServletResponse response, String token) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (token == null || !token.matches("[a-f0-9]{64}")) {
            token = (UUID.randomUUID().toString() + UUID.randomUUID()).replace("-", "");
            var cookie = ResponseCookie.from(OWNER, token).path("/api/links").httpOnly(true)
                    .sameSite("Strict").secure(request.isSecure()).maxAge(Duration.ofDays(365)).build();
            response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    record View(String id, String shortUrl, Routes routes, LocalDateTime expiresAt,
                Integer maxUses, Integer remainingUses) {
        static View of(ManagedLink link) {
            String url = ServletUriComponentsBuilder.fromCurrentContextPath()
                    .pathSegment(link.getId()).build().toUriString();
            return new View(link.getId(), url, link.getRoutes(), link.getExpiresAt(),
                    link.getMaxUses(), link.getRemainingUses());
        }
    }

    @GetMapping("/api/links")
    public List<View> list(@CookieValue(value=OWNER, required=false) String token,
                           HttpServletRequest request, HttpServletResponse response) {
        return links.list(owner(request, response, token)).stream().map(View::of).toList();
    }

    @PostMapping("/api/links")
    @ResponseStatus(HttpStatus.CREATED)
    public View create(@CookieValue(value=OWNER, required=false) String token,
                       HttpServletRequest request, HttpServletResponse response,
                       @RequestBody ManagedLinkService.Create body) {
        return View.of(links.create(owner(request, response, token), body));
    }

    @PutMapping("/api/links" + ID)
    public View edit(@PathVariable String id, @CookieValue(value=OWNER, required=false) String token,
                     HttpServletRequest request, HttpServletResponse response, @RequestBody Routes body) {
        return View.of(links.edit(id, owner(request, response, token), body));
    }

    @GetMapping(ID)
    public ResponseEntity<?> visit(@PathVariable String id,
                                   @RequestHeader(value="User-Agent", defaultValue="") String agent) {
        ManagedLink link = links.preview(id);
        if (link == null) return unavailable(false);
        if (link.getRemainingUses() == null) return redirect(link, agent, HttpStatus.FOUND);
        if (link.getRemainingUses() <= 0) return unavailable(true);
        String message = link.getMaxUses() == 1
                ? "This link can only be opened once. Continuing will use its only visit."
                : "Continuing uses one visit. Remaining visits: " + link.getRemainingUses() + ".";
        String form = """
                <form method="post" action="/open/%s">
                  <button type="submit" class="primary" name="confirm" value="yes">Continue</button>
                </form>
                """.formatted(id);
        return page(HttpStatus.OK, link.getMaxUses() == 1 ? "One-time link" : "Limited link", message, form);
    }

    @PostMapping(value="/open" + ID, consumes=MediaType.APPLICATION_FORM_URLENCODED_VALUE, params="confirm=yes")
    public ResponseEntity<?> open(@PathVariable String id,
                                  @RequestHeader(value="User-Agent", defaultValue="") String agent) {
        var link = links.consume(id);
        return link == null ? unavailable(true) : redirect(link, agent, HttpStatus.SEE_OTHER);
    }

    private ResponseEntity<?> redirect(ManagedLink link, String agent, HttpStatus status) {
        String destination = link.getRoutes().destination(agent, LocalDateTime.now());
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer").location(URI.create(destination)).build();
    }

    private ResponseEntity<String> unavailable(boolean consumed) {
        return page(consumed ? HttpStatus.GONE : HttpStatus.NOT_FOUND,
                consumed ? "Link no longer available" : "Link unavailable",
                consumed ? "This link has reached its visit limit or expired. Ask the sender for a new link."
                         : "This link has expired or does not exist.", "");
    }

    private ResponseEntity<String> page(HttpStatus status, String title, String message, String form) {
        String html = """
                <!doctype html><html lang="en"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex,nofollow">
                <title>%s · LinkLite</title><link rel="stylesheet" href="/ui/style.css"></head>
                <body><main class="wrap confirm"><img src="/ui/mark.svg" width="48" alt="LinkLite">
                <h1>%s</h1><p class="intro">%s</p>%s</main></body></html>
                """.formatted(title, title, message, form);
        return ResponseEntity.status(status).contentType(new MediaType("text", "html", StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noStore()).header("Content-Security-Policy",
                    "default-src 'none'; style-src 'self'; img-src 'self'; frame-ancestors 'none'; base-uri 'none'")
                .body(html);
    }
}
