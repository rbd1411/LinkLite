package com.thenriquedb.url_shortener.services;

import com.thenriquedb.url_shortener.repositories.redis.UrlCacheRepository;
import com.thenriquedb.url_shortener.repositories.mongo.UrlRepository;
import com.thenriquedb.url_shortener.shared.schemas.UrlCacheSchema;
import com.thenriquedb.url_shortener.shared.schemas.UrlSchema;
import com.thenriquedb.url_shortener.shared.exceptions.InvalidExpireDateException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
public class UrlService {
    @Autowired
    UrlRepository urlRepository;

    @Autowired
    UrlCacheRepository urlCacheRepository;

    public UrlSchema getUrlById(String urlHash) {
        Optional<UrlCacheSchema> urlFromCache = urlCacheRepository.findById(urlHash);

        if (urlFromCache.isPresent()) {
            UrlCacheSchema urlCacheSchema = urlFromCache.get();

            UrlSchema urlSchema = new UrlSchema();
            urlSchema.fromUrlCacheSchema(urlCacheSchema);

            return expired(urlSchema.getExpiresAt()) ? null : urlSchema;
        }

        UrlSchema foundedUrl = urlRepository.findById(urlHash).orElse(null);

        // MongoDB's periodic TTL cleanup can lag behind the actual deadline.
        if (foundedUrl == null || expired(foundedUrl.getExpiresAt())) return null;
        cache(foundedUrl);
        return foundedUrl;
    }

    private boolean expired(LocalDateTime deadline) {
        return deadline != null && !deadline.isAfter(LocalDateTime.now());
    }

    private void cache(UrlSchema link) {
        UrlCacheSchema cached = new UrlCacheSchema();
        cached.fromUrlSchema(link);
        if (cached.getExpirationInSeconds() > 0) urlCacheRepository.save(cached);
    }

    public String generateShortUrl(String originalUrl, LocalDateTime expireAt, String requestUrl) {
        if (expired(expireAt)) {
            throw new InvalidExpireDateException("Expiration date must be in the future");
        }
        UrlSchema existedUrl = urlRepository.findFirstByOriginalUrlAndExpiresAt(originalUrl, expireAt);

        if(existedUrl != null) {
           return requestUrl + "/" + existedUrl.getId();
        }

        String urlHash;
        do {
            urlHash = UUID.randomUUID()
                    .toString()
                    .replace("-","")
                    .substring(0, 10);
        } while (urlRepository.existsById(urlHash));

        UrlSchema urlSchema = new UrlSchema();
        urlSchema.setId(urlHash);
        urlSchema.setExpiresAt(expireAt);
        urlSchema.setOriginalUrl(originalUrl);

        urlRepository.save(urlSchema);

        cache(urlSchema);

        return requestUrl + "/" + urlHash;
    }
}
