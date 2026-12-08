package com.fitnexus.synchronization;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "fitnexus.etl")
public class EtlProperties {

    private boolean enabled = false;
    private String scheduleCron = "0 */5 * * * *";
    private int batchSize = 500;
    private long lookbackSeconds = 120;
    private int maxRetries = 3;
    private boolean consistencyCheckEnabled = false;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getScheduleCron() {
        return scheduleCron;
    }

    public void setScheduleCron(String scheduleCron) {
        this.scheduleCron = scheduleCron;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public long getLookbackSeconds() {
        return lookbackSeconds;
    }

    public void setLookbackSeconds(long lookbackSeconds) {
        this.lookbackSeconds = lookbackSeconds;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public boolean isConsistencyCheckEnabled() {
        return consistencyCheckEnabled;
    }

    public void setConsistencyCheckEnabled(boolean consistencyCheckEnabled) {
        this.consistencyCheckEnabled = consistencyCheckEnabled;
    }
}
