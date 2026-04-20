package com.knbts.model;

import org.mindrot.jbcrypt.BCrypt;

public class User {
    private int userId;
    private String firstName;
    private String lastName;
    private String email;
    private String passwordHash;
    private String role;
    private boolean isActive; // Variable added here

    public User() {}

    public boolean login(String password) {
        if (this.passwordHash == null || this.passwordHash.isEmpty()) {
            return false;
        }
        return BCrypt.checkpw(password, this.passwordHash);
    }

    // Getters and Setters
    public int getUserId() { return userId; }
    public void setUserId(int userId) { this.userId = userId; }

    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }

    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    // Logic added here to prevent the 'Not supported yet' or 'empty' error
    public boolean isActive() { return isActive; }
    public void setActive(boolean isActive) { 
        this.isActive = isActive; 
    }
}