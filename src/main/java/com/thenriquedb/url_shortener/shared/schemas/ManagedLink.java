package com.thenriquedb.url_shortener.shared.schemas;

import lombok.Getter;
import lombok.Setter;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.LocalDateTime;

@Getter
@Setter
@Document("managed_links")
public class ManagedLink {
    @MongoId private String id;
    @Indexed private String ownerHash;
    private LocalDateTime createdAt;
    @Indexed(name = "managed_ttl", expireAfter = "0s")
    private LocalDateTime expiresAt;
    private Integer maxUses;
    private Integer remainingUses;
    private Routes routes;

    public record Routes(String url, String androidUrl, String iosUrl,
                         LocalDateTime launchAt, String beforeLaunchUrl) {
        public String destination(String userAgent, LocalDateTime now) {
            if (launchAt != null && now.isBefore(launchAt)) return beforeLaunchUrl;
            String agent = userAgent.toLowerCase(java.util.Locale.ROOT);
            if (androidUrl != null && agent.contains("android")) return androidUrl;
            if (iosUrl != null && (agent.contains("iphone") || agent.contains("ipad")
                    || agent.contains("ipod") || (agent.contains("macintosh") && agent.contains("mobile"))))
                return iosUrl;
            return url;
        }
    }
}
