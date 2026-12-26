package com.municipality.vendorpermit.dto;

import com.municipality.vendorpermit.entity.enums.VendorCategory;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.io.Serializable;

public class VendorRegistrationDto implements Serializable {

    private String name;

    @Pattern(regexp = "^$|^[0-9+\\-\\s]{7,20}$", message = "Enter a valid mobile number")
    private String phone;

    @Email(message = "Enter a valid email address")
    @Size(max = 150, message = "Email must be under 150 characters")
    private String email;

    private String pin;

    private String confirmPin;

    @Size(max = 50, message = "ID number must be under 50 characters")
    private String idNumber;

    private VendorCategory category;

    @Size(max = 120, message = "Business/Stall name must be under 120 characters")
    private String businessName;

    @Size(max = 120, message = "Ward/Area must be under 120 characters")
    private String ward;

    @Size(max = 150, message = "Landmark must be under 150 characters")
    private String landmark;

    @Size(max = 255, message = "Address must be under 255 characters")
    private String residentialAddress;

    private Double latitude;

    private Double longitude;

    private byte[] photoData;

    private String photoContentType;

    private String photoOriginalName;

    public boolean hasPhoto() {
        return photoData != null && photoData.length > 0;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPin() {
        return pin;
    }

    public void setPin(String pin) {
        this.pin = pin;
    }

    public String getConfirmPin() {
        return confirmPin;
    }

    public void setConfirmPin(String confirmPin) {
        this.confirmPin = confirmPin;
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

    public String getPhotoOriginalName() {
        return photoOriginalName;
    }

    public void setPhotoOriginalName(String photoOriginalName) {
        this.photoOriginalName = photoOriginalName;
    }
}
