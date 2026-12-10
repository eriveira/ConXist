package com.conxist.people.adapter.web;

import java.util.List;
import com.conxist.people.PersonPrincipal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What the sign-in page and the header need (ADR 0063). Signing in starts at {@code /api/auth/sign-in/{provider}}
 * and signing out is {@code POST /api/auth/sign-out}; Spring Security answers both.
 */
@RestController
@RequestMapping("/api/auth")
class SignInController {

    private final OfferedProviders offered;

    SignInController(OfferedProviders offered) {
        this.offered = offered;
    }

    /** Which sign-in buttons to show. Open to anyone. */
    @GetMapping("/providers")
    List<String> providers() {
        return offered.ids();
    }

    /** Who is signed in; 401 for no one. */
    @GetMapping("/me")
    ResponseEntity<Me> me(@AuthenticationPrincipal PersonPrincipal person) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Me(person.personId().toString(), person.name(), person.email()));
    }

    record Me(String id, String name, String email) {
    }
}
