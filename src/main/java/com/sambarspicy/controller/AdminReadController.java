package com.sambarspicy.controller;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.sambarspicy.dto.MessageResponse;
import com.sambarspicy.dto.UserDto;
import com.sambarspicy.model.AuditLog;
import com.sambarspicy.model.User;
import com.sambarspicy.repository.AuditLogRepository;
import com.sambarspicy.repository.AuthRefreshTokenRepository;
import com.sambarspicy.repository.UserRepository;
import com.sambarspicy.service.AuditEvent;
import com.sambarspicy.exception.ResourceNotFoundException;
import com.sambarspicy.exception.DuplicateResourceException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.security.Principal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@PreAuthorize("hasRole('ADMIN')")
public class AdminReadController {
    private static final Pattern SENSITIVE = Pattern.compile(
            "password|passwd|secret|token|authorization|credential|cvv|(^|_)pan($|_)|hash",
            Pattern.CASE_INSENSITIVE);
    private final UserRepository users;
    private final AuditLogRepository audits;
    private final ObjectMapper mapper;
    private final ApplicationEventPublisher events;
    private final PasswordEncoder passwordEncoder;
    private final AuthRefreshTokenRepository refreshTokens;

    public AdminReadController(UserRepository users, AuditLogRepository audits,
                               ObjectMapper mapper, ApplicationEventPublisher events,
                               PasswordEncoder passwordEncoder, AuthRefreshTokenRepository refreshTokens) {
        this.users = users;
        this.audits = audits;
        this.mapper = mapper;
        this.events = events;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokens = refreshTokens;
    }

    @GetMapping({"/api/admin/users", "/api/v1/admin/users"})
    @Transactional(readOnly = true)
    public List<UserDto> getUsers() {
        return users.findAll(Sort.by("id")).stream().map(this::toUserDto).toList();
    }

    public record UserUpdate(@Size(max = 80) String username,
                             @JsonProperty("full_name") @Size(max = 120) String fullName,
                             @JsonProperty("is_active") Boolean isActive) {}

    @PatchMapping({"/api/admin/users/{id}", "/api/v1/admin/users/{id}"})
    @Transactional(rollbackFor = Exception.class)
    public UserDto updateUser(@PathVariable Integer id, @Valid @RequestBody UserUpdate input,
                              Principal principal) throws Exception {
        User actor = users.findByUsername(principal.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        User user = users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        UserDto before = toUserDto(user);
        if (input.username() != null) {
            String username = input.username().trim();
            if (username.isEmpty()) throw new IllegalArgumentException("Username is required");
            users.findByUsernameIgnoreCase(username).filter(other -> !other.getId().equals(id))
                    .ifPresent(other -> { throw new DuplicateResourceException("Username already exists"); });
            user.setUsername(username);
        }
        if (input.fullName() != null) {
            String fullName = input.fullName().trim();
            if (fullName.isEmpty()) throw new IllegalArgumentException("Full name is required");
            user.setFullName(fullName);
        }
        if (input.isActive() != null) {
            if (id == 1 && !input.isActive()) throw new IllegalArgumentException("Admin cannot be deactivated");
            user.setIsActive(input.isActive());
        }
        users.saveAndFlush(user);
        UserDto after = toUserDto(user);
        events.publishEvent(new AuditEvent(actor.getId(), "UPDATE", "user", id.toString(),
                mapper.writeValueAsString(before), mapper.writeValueAsString(after), null));
        return after;
    }

    public record ResetPasswordRequest(
            @NotBlank(message = "Password is required")
            @Size(min = 8, max = 128, message = "Password must be between 8 and 128 characters")
            String password) {}

    @PostMapping({"/api/admin/users/{id}/reset-password", "/api/v1/admin/users/{id}/reset-password"})
    @Transactional(rollbackFor = Exception.class)
    public ResponseEntity<MessageResponse> resetPassword(@PathVariable Integer id,
                                                          @Valid @RequestBody ResetPasswordRequest input,
                                                          Principal principal) throws Exception {
        User actor = users.findByUsername(principal.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        User user = users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User not found"));

        user.setPasswordHash(passwordEncoder.encode(input.password().trim()));
        users.saveAndFlush(user);

        refreshTokens.revokeAllActiveUserTokens(user.getId(), LocalDateTime.now());

        events.publishEvent(new AuditEvent(actor.getId(), "RESET_PASSWORD", "user", id.toString(),
                mapper.writeValueAsString(Map.of("id", id, "username", user.getUsername())),
                mapper.writeValueAsString(Map.of("id", id, "username", user.getUsername(), "password_reset", true)),
                null));

        return ResponseEntity.ok(new MessageResponse("Password reset successfully"));
    }

    @GetMapping({"/api/admin/audit-logs", "/api/v1/admin/audit-logs"})
    @Transactional(readOnly = true)
    public List<AuditDto> getAuditLogs() {
        return audits.findAll(Sort.by(Sort.Direction.DESC, "createdAt", "id")).stream()
                .map(this::toAuditDto).toList();
    }

    public record AuditDto(
            Long id,
            @JsonProperty("actor_user_id") Integer actorUserId,
            String action,
            @JsonProperty("entity_type") String entityType,
            @JsonProperty("entity_id") String entityId,
            @JsonProperty("old_data") JsonNode oldData,
            @JsonProperty("new_data") JsonNode newData,
            @JsonProperty("ip_address") String ipAddress,
            @JsonProperty("created_at") LocalDateTime createdAt) {}

    private UserDto toUserDto(User user) {
        return new UserDto(user.getId(), user.getUsername(), user.getFullName(), user.getRole(),
                user.getIsActive(), user.getLastLoginAt(), user.getCreatedAt(), user.getUpdatedAt());
    }

    private AuditDto toAuditDto(AuditLog log) {
        return new AuditDto(log.getId(), log.getActorUser() == null ? null : log.getActorUser().getId(),
                log.getAction(), log.getEntityType(), log.getEntityId(),
                redactJson(log.getOldData()), redactJson(log.getNewData()), log.getIpAddress(), log.getCreatedAt());
    }

    private JsonNode redactJson(String json) {
        if (json == null) return null;
        try {
            return redact(mapper.readTree(json));
        } catch (Exception ignored) {
            return TextNode.valueOf("[UNAVAILABLE]");
        }
    }

    private JsonNode redact(JsonNode node) {
        if (node == null) return null;
        if (node.isObject()) {
            ObjectNode result = mapper.createObjectNode();
            node.fields().forEachRemaining(entry -> result.set(entry.getKey(),
                    SENSITIVE.matcher(entry.getKey().toLowerCase(Locale.ROOT)).find()
                            ? TextNode.valueOf("[REDACTED]") : redact(entry.getValue())));
            return result;
        }
        if (node.isArray()) {
            ArrayNode result = mapper.createArrayNode();
            node.forEach(value -> result.add(redact(value)));
            return result;
        }
        if (node.isTextual()) {
            String value = node.textValue();
            if (value.startsWith("data:")) {
                return TextNode.valueOf("[IMAGE DATA OMITTED]");
            }
            String trimmed = value.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                try {
                    return redact(mapper.readTree(trimmed));
                } catch (Exception ignored) {
                    return TextNode.valueOf("[UNAVAILABLE]");
                }
            }
        }
        return node;
    }
}
