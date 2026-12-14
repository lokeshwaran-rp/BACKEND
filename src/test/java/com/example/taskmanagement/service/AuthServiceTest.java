package com.example.taskmanagement.service;

import com.example.taskmanagement.dto.AuthResponse;
import com.example.taskmanagement.dto.LoginRequest;
import com.example.taskmanagement.dto.RegisterRequest;
import com.example.taskmanagement.dto.UserResponse;
import com.example.taskmanagement.enums.Role;
import com.example.taskmanagement.exception.DuplicateEmailException;
import com.example.taskmanagement.model.User;
import com.example.taskmanagement.repository.UserRepository;
import com.example.taskmanagement.security.JwtService;
import com.example.taskmanagement.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @Mock
    private AuthenticationManager authenticationManager;

    @InjectMocks
    private AuthService authService;

    @Test
    void register_NormalizesEmailAndHashesPassword() {
        RegisterRequest request = RegisterRequest.builder()
                .name("Alice")
                .email("  Alice@Example.com ")
                .password("secret123")
                .role(Role.CREATOR)
                .build();

        User saved = User.builder()
                .id("65f000000000000000000001")
                .name("Alice")
                .email("alice@example.com")
                .password("$2a$10$encodedHash")
                .role(Role.CREATOR)
                .createdAt(Instant.now())
                .build();

        when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("$2a$10$encodedHash");
        when(userRepository.save(any(User.class))).thenReturn(saved);
        when(jwtService.generateToken(any(UserPrincipal.class))).thenReturn("jwt-token");
        when(jwtService.getExpirationMs()).thenReturn(86400000L);

        AuthResponse response = authService.register(request);

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getToken()).isEqualTo("jwt-token");
        assertThat(response.getUser().getEmail()).isEqualTo("alice@example.com");
        assertThat(response.getUser().getRole()).isEqualTo(Role.CREATOR);
    }

    @Test
    void register_DuplicateEmail_ThrowsDuplicateEmailException() {
        RegisterRequest request = RegisterRequest.builder()
                .name("Alice")
                .email("alice@example.com")
                .password("secret123")
                .role(Role.CREATOR)
                .build();

        when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(DuplicateEmailException.class);
    }

    @Test
    void login_InvalidCredentials_ThrowsBadCredentials() {
        LoginRequest request = LoginRequest.builder()
                .email("alice@example.com")
                .password("wrong")
                .build();

        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void login_ValidCredentials_ReturnsTokenAndUser() {
        User user = User.builder()
                .id("65f000000000000000000001")
                .name("Alice")
                .email("alice@example.com")
                .password("$2a$10$encodedHash")
                .role(Role.CREATOR)
                .createdAt(Instant.now())
                .build();
        UserPrincipal principal = new UserPrincipal(user);
        Authentication auth = mock(Authentication.class);

        when(auth.getPrincipal()).thenReturn(principal);
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class))).thenReturn(auth);
        when(jwtService.generateToken(principal)).thenReturn("jwt-token");
        when(jwtService.getExpirationMs()).thenReturn(86400000L);

        AuthResponse response = authService.login(new LoginRequest("alice@example.com", "secret123"));

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.getToken()).isEqualTo("jwt-token");
        assertThat(response.getUser().getRole()).isEqualTo(Role.CREATOR);
    }

    @Test
    void getCurrentUser_ReturnsProfileWithoutPassword() {
        User user = User.builder()
                .id("65f000000000000000000001")
                .name("Alice")
                .email("alice@example.com")
                .password("$2a$10$encodedHash")
                .role(Role.CREATOR)
                .createdAt(Instant.now())
                .build();
        UserPrincipal principal = new UserPrincipal(user);

        when(userRepository.findById("65f000000000000000000001")).thenReturn(Optional.of(user));

        UserResponse response = authService.getCurrentUser(principal);

        assertThat(response.getId()).isEqualTo("65f000000000000000000001");
        assertThat(response.getEmail()).isEqualTo("alice@example.com");
    }
}
