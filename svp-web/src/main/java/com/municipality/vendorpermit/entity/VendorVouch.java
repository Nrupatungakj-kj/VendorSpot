package com.municipality.vendorpermit.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(
    name = "vendor_vouches",
    uniqueConstraints = @UniqueConstraint(columnNames = {"voucher_vendor_id", "target_vendor_id"})
)
public class VendorVouch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "voucher_vendor_id", nullable = false)
    private Vendor voucherVendor;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "target_vendor_id", nullable = false)
    private Vendor targetVendor;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
    }

    public VendorVouch() {
    }

    public VendorVouch(Vendor voucherVendor, Vendor targetVendor) {
        this.voucherVendor = voucherVendor;
        this.targetVendor = targetVendor;
    }

    public Long getId() {
        return id;
    }

    public Vendor getVoucherVendor() {
        return voucherVendor;
    }

    public Vendor getTargetVendor() {
        return targetVendor;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
