package com.thenriquedb.url_shortener.controllers;

import com.thenriquedb.url_shortener.dtos.UrlRecordDto;
import com.thenriquedb.url_shortener.dtos.UrlResponseRecordDto;
import com.thenriquedb.url_shortener.shared.schemas.UrlSchema;
import com.thenriquedb.url_shortener.services.UrlService;
import com.thenriquedb.url_shortener.shared.exceptions.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

@RestController
@RequestMapping("/")
public class UrlController {
    @Autowired
    UrlService urlService;

    @PostMapping("/shorten")
    public ResponseEntity<UrlResponseRecordDto> shortenUrl(@RequestBody UrlRecordDto urlRecord) {
        URI target;
        try {
            target = URI.create(urlRecord.url() == null ? "" : urlRecord.url().strip());
        } catch (IllegalArgumentException e) {
            throw new BusinessException("Enter a valid URL.", HttpStatus.BAD_REQUEST);
        }
        if (target.getHost() == null || target.getUserInfo() != null ||
                !("https".equalsIgnoreCase(target.getScheme()) || "http".equalsIgnoreCase(target.getScheme()))) {
            throw new BusinessException("Enter a full HTTP or HTTPS URL.", HttpStatus.BAD_REQUEST);
        }
        LocalDateTime expiresAt = null;
        if (urlRecord.expiresAt() != null && !urlRecord.expiresAt().isBlank()) {
            try {
                expiresAt = LocalDateTime.parse(urlRecord.expiresAt());
            } catch (DateTimeParseException e) {
                throw new BusinessException("Enter a valid local date and time.", HttpStatus.BAD_REQUEST);
            }
        }
        String requestUrl = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        String shortUrl = urlService.generateShortUrl(target.toASCIIString(), expiresAt, requestUrl);

        return ResponseEntity.ok().body(new UrlResponseRecordDto(shortUrl, expiresAt));
    }

    @GetMapping("/{id:[a-f0-9]{10}}")
    public ResponseEntity<?> redirect(@PathVariable String id) {
        UrlSchema urlSchema = urlService.getUrlById(id);

        if (urlSchema == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setCacheControl("no-store");
        headers.set("Location", urlSchema.getOriginalUrl());

        return ResponseEntity.status(HttpStatus.FOUND).headers(headers).build();
    }
}
