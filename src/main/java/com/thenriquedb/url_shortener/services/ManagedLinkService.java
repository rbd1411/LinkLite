package com.thenriquedb.url_shortener.services;

import com.thenriquedb.url_shortener.shared.exceptions.BusinessException;
import com.thenriquedb.url_shortener.shared.schemas.ManagedLink;
import com.thenriquedb.url_shortener.shared.schemas.ManagedLink.Routes;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.springframework.data.domain.Sort.Direction.DESC;
import static org.springframework.data.domain.Sort.by;
import static org.springframework.data.mongodb.core.FindAndModifyOptions.options;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@Service
@RequiredArgsConstructor
public class ManagedLinkService {
    private final MongoTemplate mongo;

    public record Create(Routes routes, LocalDateTime expiresAt, Integer maxUses) {}

    private static BusinessException invalid(String message) {
        return new BusinessException(message, HttpStatus.BAD_REQUEST);
    }

    private static String validateUrl(String value) {
        if (value == null || value.isBlank()) return null;
        if (value.length() > 8192) throw invalid("URL is too long.");
        try {
            URI uri = URI.create(value.strip());
            if (uri.getHost() != null && uri.getUserInfo() == null && uri.getPort() <= 65535
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException ignored) {
            // Share one validation message for all destination fields.
        }
        throw invalid("Use a valid HTTP or HTTPS address for every destination.");
    }

    private static Routes validateRoutes(Routes routes, LocalDateTime expiry) {
        if (routes == null || validateUrl(routes.url()) == null) throw invalid("Enter a destination URL.");
        String before = validateUrl(routes.beforeLaunchUrl());
        if ((routes.launchAt() == null) != (before == null))
            throw invalid("Set both a launch time and a pre-launch URL, or leave both empty.");
        if (expiry != null && routes.launchAt() != null && !routes.launchAt().isBefore(expiry))
            throw invalid("Launch must come before expiry.");
        return new Routes(validateUrl(routes.url()), validateUrl(routes.androidUrl()),
                validateUrl(routes.iosUrl()), routes.launchAt(), before);
    }

    public ManagedLink create(String owner, Create request) {
        var now = LocalDateTime.now();
        if (request.expiresAt() != null && !request.expiresAt().isAfter(now))
            throw invalid("Choose an expiry in the future.");
        Integer limit = request.maxUses();
        if (limit != null && (limit < 1 || limit > 10000))
            throw invalid("Choose between 1 and 10,000 uses.");
        ManagedLink link = new ManagedLink();
        link.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        link.setOwnerHash(owner);
        link.setRoutes(validateRoutes(request.routes(), request.expiresAt()));
        link.setCreatedAt(now);
        link.setExpiresAt(request.expiresAt());
        link.setMaxUses(limit);
        link.setRemainingUses(limit);
        return mongo.insert(link);
    }

    public List<ManagedLink> list(String owner) {
        return mongo.find(query(where("ownerHash").is(owner)).with(by(DESC, "createdAt")), ManagedLink.class);
    }

    private static Query active(String id) {
        return query(where("_id").is(id)).addCriteria(new Criteria().orOperator(
                where("expiresAt").is(null), where("expiresAt").gt(LocalDateTime.now())));
    }

    public ManagedLink edit(String id, String owner, Routes routes) {
        var link = mongo.findOne(active(id).addCriteria(where("ownerHash").is(owner)), ManagedLink.class);
        if (link == null) throw new BusinessException("This link is unavailable in this browser.", HttpStatus.NOT_FOUND);
        var replacement = validateRoutes(routes, link.getExpiresAt());
        // Keep the counter and deadline untouched even if someone opens the link during an edit.
        Query filter = active(id).addCriteria(where("ownerHash").is(owner));
        if (link.getMaxUses() != null) filter.addCriteria(where("remainingUses").gt(0));
        var updated = mongo.findAndModify(filter, Update.update("routes", replacement),
                options().returnNew(true), ManagedLink.class);
        if (updated == null) throw new BusinessException("This link is used up or expired.", HttpStatus.GONE);
        return updated;
    }

    public ManagedLink preview(String id) {
        return mongo.findOne(active(id), ManagedLink.class);
    }

    public ManagedLink consume(String id) {
        // MongoDB tests the condition and decrements in one indivisible document update.
        // Never serve a capped link from the legacy redirect cache.
        return mongo.findAndModify(active(id).addCriteria(where("remainingUses").gt(0)),
                new Update().inc("remainingUses", -1), options().returnNew(true), ManagedLink.class);
    }
}
