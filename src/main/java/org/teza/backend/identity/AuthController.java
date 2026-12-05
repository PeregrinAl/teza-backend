package org.teza.backend.identity;

import java.security.Principal;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {
    record CsrfResponse(String headerName, String parameterName, String token) {}
    record EditorResponse(String username) {}

    @GetMapping("/csrf")
    CsrfResponse csrf(@Parameter(hidden = true) CsrfToken token) {
        return new CsrfResponse(token.getHeaderName(), token.getParameterName(), token.getToken());
    }

    @GetMapping("/me")
    EditorResponse me(Principal principal) {
        return new EditorResponse(principal.getName());
    }
}
