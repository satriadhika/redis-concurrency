package com.example.redisconcurrency.controller;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.redisconcurrency.config.AppProperties;
import com.example.redisconcurrency.dto.LoginRequest;
import com.example.redisconcurrency.dto.TokenResponse;
import com.example.redisconcurrency.security.JwtService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final long expirationMs;

    public AuthController(AuthenticationManager authenticationManager,
                          JwtService jwtService,
                          AppProperties properties) {
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.expirationMs = properties.jwt().expirationMs();
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.username(), request.password()));
        UserDetails user = (UserDetails) authentication.getPrincipal();
        return TokenResponse.bearer(jwtService.generateToken(user), expirationMs);
    }
}
