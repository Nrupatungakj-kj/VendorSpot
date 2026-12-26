package com.municipality.vendorpermit.entity;

import com.municipality.vendorpermit.entity.enums.PermitStatus;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "permits")
public class Permit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String permitNumber;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "vendor_id", nullable = false)
    private Vendor vendor;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "microzone_id", nullable = false)
    private Microzone microzone;

    @Column(nullable = false, length = 30)
    private String spotNumber;

    @Column(length = 255)
    private String spotAddress;

    @Column(length = 150)
    private String spotLandmark;

    private Double spotLatitude;

    private Double spotLongitude;

    @Column(nullable = false)
    private LocalDate issueDate;

    @Column(nullable = false)
    private LocalDate expiryDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PermitStatus status = PermitStatus.ACTIVE;

    @Column(nullable = false)
    private int renewalCount = 0;

    private LocalDateTime lastRenewedAt;

    @OneToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "application_id")
    private PermitApplication application;

    @Column(length = 400)
    private String revocationReason;

    @Transient
    private String shift;

    @Transient
    private String rawSlotNo;

    @Transient
    private String rawStatus;

    public Permit() {
    }

    @Transient
    public long getDaysRemaining() {
        if (expiryDate == null) {
            return 0;
        }
        return ChronoUnit.DAYS.between(LocalDate.now(), expiryDate);
    }

    @Transient
    public boolean isExpiringSoon() {
        if (status != PermitStatus.ACTIVE || expiryDate == null) {
            return false;
        }
        long days = getDaysRemaining();
        return days >= 0 && days <= 30;
    }

    @Transient
    public boolean isCurrentlyValid() {
        return status == PermitStatus.ACTIVE
                && expiryDate != null
                && !expiryDate.isBefore(LocalDate.now());
    }

    @Transient
    public boolean hasSpotCoordinates() {
        return spotLatitude != null && spotLongitude != null;
    }

    public String getShift() {
        return shift;
    }

    public void setShift(String shift) {
        this.shift = shift;
    }

    public String getRawSlotNo() {
        return rawSlotNo;
    }

    public void setRawSlotNo(String rawSlotNo) {
        this.rawSlotNo = rawSlotNo;
    }

    public String getRawStatus() {
        return rawStatus;
    }

    public void setRawStatus(String rawStatus) {
        this.rawStatus = rawStatus;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getPermitNumber() {
        return permitNumber;
    }

    public void setPermitNumber(String permitNumber) {
        this.permitNumber = permitNumber;
    }

    public Vendor getVendor() {
        return vendor;
    }

    public void setVendor(Vendor vendor) {
        this.vendor = vendor;
    }

    public Microzone getMicrozone() {
        return microzone;
    }

    public void setMicrozone(Microzone microzone) {
        this.microzone = microzone;
    }

    public String getSpotNumber() {
        return spotNumber;
    }

    public void setSpotNumber(String spotNumber) {
        this.spotNumber = spotNumber;
    }

    public String getSpotAddress() {
        return spotAddress;
    }

    public void setSpotAddress(String spotAddress) {
        this.spotAddress = spotAddress;
    }

    public String getSpotLandmark() {
        return spotLandmark;
    }

    public void setSpotLandmark(String spotLandmark) {
        this.spotLandmark = spotLandmark;
    }

    public Double getSpotLatitude() {
        return spotLatitude;
    }

    public void setSpotLatitude(Double spotLatitude) {
        this.spotLatitude = spotLatitude;
    }

    public Double getSpotLongitude() {
        return spotLongitude;
    }

    public void setSpotLongitude(Double spotLongitude) {
        this.spotLongitude = spotLongitude;
    }

    public LocalDate getIssueDate() {
        return issueDate;
    }

    public void setIssueDate(LocalDate issueDate) {
        this.issueDate = issueDate;
    }

    public LocalDate getExpiryDate() {
        return expiryDate;
    }

    public void setExpiryDate(LocalDate expiryDate) {
        this.expiryDate = expiryDate;
    }

    public PermitStatus getStatus() {
        return status;
    }

    public void setStatus(PermitStatus status) {
        this.status = status;
    }

    public int getRenewalCount() {
        return renewalCount;
    }

    public void setRenewalCount(int renewalCount) {
        this.renewalCount = renewalCount;
    }

    public LocalDateTime getLastRenewedAt() {
        return lastRenewedAt;
    }

    public void setLastRenewedAt(LocalDateTime lastRenewedAt) {
        this.lastRenewedAt = lastRenewedAt;
    }

    public PermitApplication getApplication() {
        return application;
    }

    public void setApplication(PermitApplication application) {
        this.application = application;
    }

    public String getRevocationReason() {
        return revocationReason;
    }

    public void setRevocationReason(String revocationReason) {
        this.revocationReason = revocationReason;
    }
}
