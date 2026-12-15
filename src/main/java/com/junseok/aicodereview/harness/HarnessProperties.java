package com.junseok.aicodereview.harness;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "harness")
public record HarnessProperties(
        String url,
        String key
) {
    @Override
    public String toString() {
        return "HarnessProperties[url=" + url + "]";
    }
}
