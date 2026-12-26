package com.municipality.vendorpermit.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "svp.verification")
public class VerificationProperties {

    private boolean autoVerifyEnabled = true;
    private int minPeerVouches = 2;
    private boolean requireIdNumber = true;
    private boolean requirePhoto = true;
    private boolean requireLocation = true;
    private boolean allowAssistedDirectVerify = false;

    public boolean isAutoVerifyEnabled() {
        return autoVerifyEnabled;
    }

    public void setAutoVerifyEnabled(boolean autoVerifyEnabled) {
        this.autoVerifyEnabled = autoVerifyEnabled;
    }

    public int getMinPeerVouches() {
        return minPeerVouches;
    }

    public void setMinPeerVouches(int minPeerVouches) {
        this.minPeerVouches = minPeerVouches;
    }

    public boolean isRequireIdNumber() {
        return requireIdNumber;
    }

    public void setRequireIdNumber(boolean requireIdNumber) {
        this.requireIdNumber = requireIdNumber;
    }

    public boolean isRequirePhoto() {
        return requirePhoto;
    }

    public void setRequirePhoto(boolean requirePhoto) {
        this.requirePhoto = requirePhoto;
    }

    public boolean isRequireLocation() {
        return requireLocation;
    }

    public void setRequireLocation(boolean requireLocation) {
        this.requireLocation = requireLocation;
    }

    public boolean isAllowAssistedDirectVerify() {
        return allowAssistedDirectVerify;
    }

    public void setAllowAssistedDirectVerify(boolean allowAssistedDirectVerify) {
        this.allowAssistedDirectVerify = allowAssistedDirectVerify;
    }
}
