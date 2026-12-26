package com.municipality.vendorpermit.entity;

import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.VerificationStatus;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

@Entity
@Table(name = "vendors")
public class Vendor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 30)
    private String vendorCode;

    @OneToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true)
    private User user;

    @Column(length = 50)
    private String idNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private VendorCategory category;

    @Column(length = 120)
    private String businessName;

    @Column(length = 120)
    private String ward;

    @Column(length = 150)
    private String landmark;

    @Column(length = 255)
    private String residentialAddress;

    private Double latitude;

    private Double longitude;

    @JdbcTypeCode(SqlTypes.LONGVARBINARY)
    @Column(name = "photo_data", length = 6000000)
    private byte[] photoData;

    @Column(length = 80)
    private String photoContentType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private VerificationStatus verificationStatus = VerificationStatus.UNVERIFIED;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "registered_by_user_id")
    private User registeredByUser;

    @Column(nullable = false, updatable = false)
    private LocalDateTime registeredAt;

    @PrePersist
    protected void onCreate() {
        this.registeredAt = LocalDateTime.now();
        if (this.verificationStatus == null) {
            this.verificationStatus = VerificationStatus.UNVERIFIED;
        }
    }

    public Vendor() {
    }

    public Vendor(User user, String vendorCode, String idNumber, VendorCategory category,
                  String businessName, String residentialAddress) {
        this.user = user;
        this.vendorCode = vendorCode;
        this.idNumber = idNumber;
        this.category = category;
        this.businessName = businessName;
        this.residentialAddress = residentialAddress;
    }

    @Transient
    public boolean hasPhoto() {
        return photoData != null && photoData.length > 0;
    }

    @Transient
    public boolean hasCoordinates() {
        return latitude != null && longitude != null;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getVendorCode() {
        return vendorCode;
    }

    public void setVendorCode(String vendorCode) {
        this.vendorCode = vendorCode;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public String getIdNumber() {
        return idNumber;
    }

    public void setIdNumber(String idNumber) {
        this.idNumber = idNumber;
    }

    public VendorCategory getCategory() {
        return category;
    }

    public void setCategory(VendorCategory category) {
        this.category = category;
    }

    public String getBusinessName() {
        return businessName;
    }

    public void setBusinessName(String businessName) {
        this.businessName = businessName;
    }

    public String getWard() {
        return ward;
    }

    public void setWard(String ward) {
        this.ward = ward;
    }

    public String getLandmark() {
        return landmark;
    }

    public void setLandmark(String landmark) {
        this.landmark = landmark;
    }

    public String getResidentialAddress() {
        return residentialAddress;
    }

    public void setResidentialAddress(String residentialAddress) {
        this.residentialAddress = residentialAddress;
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public byte[] getPhotoData() {
        return photoData;
    }

    public void setPhotoData(byte[] photoData) {
        this.photoData = photoData;
    }

    public String getPhotoContentType() {
        return photoContentType;
    }

    public void setPhotoContentType(String photoContentType) {
        this.photoContentType = photoContentType;
    }

    public VerificationStatus getVerificationStatus() {
        return verificationStatus;
    }

    public void setVerificationStatus(VerificationStatus verificationStatus) {
        this.verificationStatus = verificationStatus;
    }

    public User getRegisteredByUser() {
        return registeredByUser;
    }

    public void setRegisteredByUser(User registeredByUser) {
        this.registeredByUser = registeredByUser;
    }

    public LocalDateTime getRegisteredAt() {
        return registeredAt;
    }

    public void setRegisteredAt(LocalDateTime registeredAt) {
        this.registeredAt = registeredAt;
    }
}
