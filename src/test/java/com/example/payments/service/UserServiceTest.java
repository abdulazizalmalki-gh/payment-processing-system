package com.example.payments.service;

import com.example.payments.domain.KycStatus;
import com.example.payments.domain.User;
import com.example.payments.repository.UserRepository;
import com.example.payments.service.exception.EmailAlreadyExistsException;
import com.example.payments.service.exception.UserNotFoundException;
import com.example.payments.web.dto.CreateUserRequest;
import com.example.payments.web.dto.UpdateUserRequest;
import com.example.payments.web.dto.UserResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    private UserService service() {
        return new UserService(userRepository);
    }

    private User existingUser() {
        return new User("Existing", "existing@example.com", KycStatus.PENDING,
                new BigDecimal("10000"), Instant.now().minus(Duration.ofDays(10)));
    }

    @Test
    void createAppliesDefaults() {
        when(userRepository.findByEmail("new@example.com")).thenReturn(Optional.empty());

        UserResponse response = service().create(new CreateUserRequest("New User", "new@example.com", null, null));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertThat(captor.getValue().getKycStatus()).isEqualTo(KycStatus.PENDING);
        assertThat(captor.getValue().getApprovalLimit()).isEqualByComparingTo("10000");
        assertThat(response.id()).isEqualTo(captor.getValue().getId());
        assertThat(response.email()).isEqualTo("new@example.com");
    }

    @Test
    void createWithExplicitKycAndLimit() {
        when(userRepository.findByEmail("vip@example.com")).thenReturn(Optional.empty());

        UserResponse response = service().create(
                new CreateUserRequest("VIP", "vip@example.com", "VERIFIED", new BigDecimal("50000")));

        assertThat(response.kycStatus()).isEqualTo(KycStatus.VERIFIED);
        assertThat(response.approvalLimit()).isEqualByComparingTo("50000");
    }

    @Test
    void emailIsNormalizedToLowercase() {
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.empty());

        service().create(new CreateUserRequest("User", "USER@Example.COM", null, null));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertThat(captor.getValue().getEmail()).isEqualTo("user@example.com");
    }

    @Test
    void blankNameIsRejected() {
        assertThatThrownBy(() -> service().create(new CreateUserRequest("  ", "a@b.com", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
    }

    @Test
    void missingEmailIsRejected() {
        assertThatThrownBy(() -> service().create(new CreateUserRequest("Name", null, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("email");
    }

    @Test
    void invalidEmailIsRejected() {
        assertThatThrownBy(() -> service().create(new CreateUserRequest("Name", "not-an-email", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("email");
    }

    @Test
    void duplicateEmailIsRejected() {
        when(userRepository.findByEmail("dup@example.com")).thenReturn(Optional.of(existingUser()));

        assertThatThrownBy(() -> service().create(new CreateUserRequest("Dup", "dup@example.com", null, null)))
                .isInstanceOf(EmailAlreadyExistsException.class);
    }

    @Test
    void negativeApprovalLimitIsRejected() {
        assertThatThrownBy(() -> service().create(
                new CreateUserRequest("Name", "n@example.com", null, new BigDecimal("-1"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("approvalLimit");
    }

    @Test
    void approvalLimitWithThreeDecimalsIsRejected() {
        assertThatThrownBy(() -> service().create(
                new CreateUserRequest("Name", "n@example.com", null, new BigDecimal("100.123"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("decimal");
    }

    @Test
    void invalidKycStatusIsRejected() {
        assertThatThrownBy(() -> service().create(new CreateUserRequest("Name", "n@example.com", "GOLD", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("kycStatus");
    }

    @Test
    void getReturnsUser() {
        User user = existingUser();
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        UserResponse response = service().get(user.getId());

        assertThat(response.id()).isEqualTo(user.getId());
        assertThat(response.name()).isEqualTo("Existing");
    }

    @Test
    void getUnknownUserThrows() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().get(id)).isInstanceOf(UserNotFoundException.class);
    }

    @Test
    void updateChangesOnlyProvidedFields() {
        User user = existingUser();
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        UserResponse response = service().update(user.getId(),
                new UpdateUserRequest("Renamed", null, null));

        assertThat(response.name()).isEqualTo("Renamed");
        assertThat(response.kycStatus()).isEqualTo(KycStatus.PENDING); // unchanged
        assertThat(response.approvalLimit()).isEqualByComparingTo("10000"); // unchanged
        verify(userRepository).save(user);
    }

    @Test
    void updateKycAndApprovalLimit() {
        User user = existingUser();
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        UserResponse response = service().update(user.getId(),
                new UpdateUserRequest(null, "VERIFIED", new BigDecimal("50000")));

        assertThat(response.kycStatus()).isEqualTo(KycStatus.VERIFIED);
        assertThat(response.approvalLimit()).isEqualByComparingTo("50000");
        assertThat(response.name()).isEqualTo("Existing");
    }

    @Test
    void updateWithInvalidKycIsRejected() {
        User user = existingUser();
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service().update(user.getId(), new UpdateUserRequest(null, "GOLD", null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void updateWithBlankNameIsRejected() {
        User user = existingUser();
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service().update(user.getId(), new UpdateUserRequest("   ", null, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void updateUnknownUserThrows() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().update(id, new UpdateUserRequest("X", null, null)))
                .isInstanceOf(UserNotFoundException.class);
    }
}
