package com.eranitor.tcc.controller;

import com.eranitor.tcc.services.UsuarioService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Ações administrativas — o filter chain exige ROLE_ADMIN para /admin/**. */
@RestController
@RequestMapping("/admin")
public class AdminController {

    @Autowired
    private UsuarioService usuarioService;

    @PostMapping("/usuarios/{id}/revogar-sessoes")
    public ResponseEntity<Void> revogarSessoes(@PathVariable Long id) {
        try {
            usuarioService.revogarSessoes(id);
            return ResponseEntity.noContent().build();
        } catch (RuntimeException exception) {
            return ResponseEntity.notFound().build();
        }
    }
}
