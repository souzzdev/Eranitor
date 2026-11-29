package com.eranitor.tcc.controller;

import com.eranitor.tcc.dto.AuthenticationDTO;
import com.eranitor.tcc.dto.ErrorResponseDTO;
import com.eranitor.tcc.dto.LoginResponseDTO;
import com.eranitor.tcc.dto.RegisterDTO;
import com.eranitor.tcc.dto.RegisterResponseDTO;
import com.eranitor.tcc.services.AuthorizationService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth")
public class AuthenticationController {

    @Autowired
    private AuthorizationService authorizationService;

    @PostMapping("/login")
    public ResponseEntity<?> login(
            @RequestBody @Valid AuthenticationDTO data) {

        try {

            return ResponseEntity.ok(
                    authorizationService.login(data)
            );

        } catch (BadCredentialsException e) {

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ErrorResponseDTO(
                            401,
                            "Email ou senha inválidos"
                    ));
        }
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(
            @RequestBody @Valid RegisterDTO data) {

        try {

            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(RegisterResponseDTO.sucesso(
                            authorizationService.register(data)
                    ));

        } catch (IllegalArgumentException e) {

            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new ErrorResponseDTO(
                            409,
                            e.getMessage()
                    ));
        }
    }

    @GetMapping("/validate")
    public ResponseEntity<?> validateToken(
            @RequestHeader("Authorization") String authHeader) {

        authorizationService.validateToken(authHeader);

        return ResponseEntity.ok("Token válido");
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refreshToken(
            @RequestHeader("Authorization") String authHeader) {

        return ResponseEntity.ok(
                authorizationService.refreshToken(authHeader)
        );
    }

    /** Requer Bearer: o filtro carrega o usuário antes do controller. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout() {
        authorizationService.logout();
        return ResponseEntity.noContent().build();
    }
}