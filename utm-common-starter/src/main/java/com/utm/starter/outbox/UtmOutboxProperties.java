package com.utm.starter.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "utm.outbox")
public class UtmOutboxProperties {

    private boolean enabled = false;
    private String tableName = "outbox_events";
    private int batchSize = 50;
    private long sendTimeoutMs = 10_000L;
    private long pollIntervalMs = 5_000L;
    private boolean pollerEnabled = true;
    private int maxRetries = 10;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTableName() {
        return tableName;
    }

    public void setTableName(String tableName) {
        this.tableName = tableName;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public long getSendTimeoutMs() {
        return sendTimeoutMs;
    }

    public void setSendTimeoutMs(long sendTimeoutMs) {
        this.sendTimeoutMs = sendTimeoutMs > 0 ? sendTimeoutMs : 10_000L;
    }

    public long getPollIntervalMs() {
        return pollIntervalMs;
    }

    public void setPollIntervalMs(long pollIntervalMs) {
        this.pollIntervalMs = pollIntervalMs > 0 ? pollIntervalMs : 5_000L;
    }

    public boolean isPollerEnabled() {
        return pollerEnabled;
    }

    public void setPollerEnabled(boolean pollerEnabled) {
        this.pollerEnabled = pollerEnabled;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries > 0 ? maxRetries : 10;
    }
}
