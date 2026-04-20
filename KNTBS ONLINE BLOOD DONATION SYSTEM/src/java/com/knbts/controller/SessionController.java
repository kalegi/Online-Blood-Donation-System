package com.knbts.controller;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.PrintWriter;

@WebServlet("/api/auth/session")
public class SessionController extends HttpServlet {
    
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) 
            throws ServletException, IOException {
        
        // 1. Prevent the browser from caching a broken logout state
        response.setHeader("Cache-Control", "no-cache, no-store, must-revalidate");
        response.setContentType("application/json");
        PrintWriter out = response.getWriter();
        
        // 2. Get the session, but don't create a new empty one
        HttpSession session = request.getSession(false);

        // 3. ✨ THE FIX: Check if the session exists and has the "user_id"
        if (session != null && session.getAttribute("user_id") != null) {
            
            String role = (String) session.getAttribute("role");
            String firstName = (String) session.getAttribute("firstName");
            
            // Failsafes just in case the database is missing a name
            if (firstName == null) firstName = "Donor";
            if (role == null) role = "DONOR";

            // Tell the HTML JavaScript: "Success, do NOT redirect!"
            response.setStatus(HttpServletResponse.SC_OK);
            out.print("{\"status\":\"success\", \"firstName\":\"" + firstName + "\", \"role\":\"" + role + "\"}");
            
        } else {
            // Kick out if the session is completely dead
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            out.print("{\"status\":\"error\", \"message\":\"No valid session found\"}");
        }
    }
}