package com.knbts.model;

import java.util.Date;
import java.util.concurrent.TimeUnit;

public class Donor {
    private int donorId;
    private int userId;
    private String fullName;
    private String bloodType;   // A, B, AB, O
    private String rhFactor;    // POSITIVE, NEGATIVE
    private Date dateOfBirth;
    private String phone;
    private String county;
    private boolean isEligible;
    private Date lastDonationDate;
    private int totalDonations;

    // Default constructor
    public Donor() {}

    // Eligibility Logic
    public boolean checkEligibility() {
        if (lastDonationDate == null) return true;
        
        // Calculate days between last donation and today
        long diff = new Date().getTime() - lastDonationDate.getTime();
        long days = diff / (1000 * 60 * 60 * 24);
        
        // Must wait 56 days between donations
        return days >= 56; 
    }

    /** * ADDED: Helper to calculate exact days for the Dashboard Metric Card
     */
    public long getDaysSinceLastDonation() {
        if (lastDonationDate == null) return 999; // Represents "Never Donated"
        long diffInMillies = Math.abs(new Date().getTime() - lastDonationDate.getTime());
        return TimeUnit.DAYS.convert(diffInMillies, TimeUnit.MILLISECONDS);
    }

    public String getFullBloodType() {
        if (bloodType == null || rhFactor == null) return "Unknown";
        return bloodType + (rhFactor.equals("POSITIVE") ? "+" : "-");
    }

    // Getters & Setters
    public int getDonorId()                 { return donorId; }
    public void setDonorId(int donorId)     { this.donorId = donorId; }
    
    public int getUserId()                  { return userId; }
    public void setUserId(int userId)       { this.userId = userId; }
    
    public String getFullName()             { return fullName; }
    public void setFullName(String f)       { this.fullName = f; }
    
    public String getBloodType()            { return bloodType; }
    public void setBloodType(String b)      { this.bloodType = b; }
    
    public String getRhFactor()             { return rhFactor; }
    public void setRhFactor(String r)       { this.rhFactor = r; }
    
    public Date getDateOfBirth()            { return dateOfBirth; }
    public void setDateOfBirth(Date d)      { this.dateOfBirth = d; }
    
    public String getPhone()                { return phone; }
    public void setPhone(String phone)      { this.phone = phone; }
    
    public String getCounty()               { return county; }
    public void setCounty(String county)    { this.county = county; }
    
    public boolean isEligible()             { return isEligible; }
    public void setEligible(boolean e)      { this.isEligible = e; }
    
    public Date getLastDonationDate()       { return lastDonationDate; }
    public void setLastDonationDate(Date l) { this.lastDonationDate = l; }
    
    public int getTotalDonations()          { return totalDonations; }
    public void setTotalDonations(int td)   { this.totalDonations = td; }
}