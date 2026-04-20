/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.knbts.dao;

/**
 *
 * @author PC
 */
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class Databaseconnection {
    
    private static final String URL  = "jdbc:mysql://localhost:3307/blooddonationsystem";
    private static final String USER = "root";
    private static final String PASS = "Kalegihastowork8#";  

    public static Connection getConnection() throws SQLException {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            System.out.println("MySQL Driver not found! Ensure the JAR is added to your Libraries folder.");
            e.printStackTrace();
        }
        return DriverManager.getConnection(URL, USER, PASS);
    }

    // --- TEMPORARY TEST METHOD ---
    public static void main(String[] args) {
        try {
            Connection conn = getConnection();
            if (conn != null) {
                System.out.println("SUCCESS! Connected to the KNBTS MySQL Database!");
            }
        } catch (SQLException e) {
            System.out.println("FAILED! Could not connect to the database.");
            e.printStackTrace();
        }
    }
}
