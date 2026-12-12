package com.municipality.vendorpermit.dto;

import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.Violation;

import java.util.List;

public class InspectionLookupResult {
    private String searchedPermitNumber;
    private Microzone inspectedZone;
    private Permit permit;
    private boolean found;
    private boolean validPermit;
    private boolean zoneMatches;
    private String summaryMessage;
    private List<Violation> vendorViolations;

    public String getSearchedPermitNumber() {
        return searchedPermitNumber;
    }

    public void setSearchedPermitNumber(String searchedPermitNumber) {
        this.searchedPermitNumber = searchedPermitNumber;
    }

    public Microzone getInspectedZone() {
        return inspectedZone;
    }

    public void setInspectedZone(Microzone inspectedZone) {
        this.inspectedZone = inspectedZone;
    }

    public Permit getPermit() {
        return permit;
    }

    public void setPermit(Permit permit) {
        this.permit = permit;
    }

    public boolean isFound() {
        return found;
    }

    public void setFound(boolean found) {
        this.found = found;
    }

    public boolean isValidPermit() {
        return validPermit;
    }

    public void setValidPermit(boolean validPermit) {
        this.validPermit = validPermit;
    }

    public boolean isZoneMatches() {
        return zoneMatches;
    }

    public void setZoneMatches(boolean zoneMatches) {
        this.zoneMatches = zoneMatches;
    }

    public String getSummaryMessage() {
        return summaryMessage;
    }

    public void setSummaryMessage(String summaryMessage) {
        this.summaryMessage = summaryMessage;
    }

    public List<Violation> getVendorViolations() {
        return vendorViolations;
    }

    public void setVendorViolations(List<Violation> vendorViolations) {
        this.vendorViolations = vendorViolations;
    }
}
