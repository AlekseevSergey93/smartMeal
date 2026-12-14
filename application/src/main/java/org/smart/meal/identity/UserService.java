package org.smart.meal.identity;

import org.smart.meal.i18n.AppLocale;
import org.smart.meal.identity.domain.User;
import org.smart.meal.identity.domain.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * @param requestLocale language of the request, used when the request does not specify a locale
     */
    @Transactional
    public UserResponse createUser(CreateUserRequest request, AppLocale requestLocale) {

        if (userRepository.existsByEmail(request.email())) {
            throw new UserAlreadyExistsException(request.email());
        }

        AppLocale locale = request.locale() == null ? requestLocale : parseLocale(request.locale());
        String passwordHash = passwordEncoder.encode(request.password());

        User user = new User(
                request.email(),
                passwordHash,
                locale
        );

        User savedUser;
        try {
            // flush so a concurrent insert with the same email fails here, not after commit
            savedUser = userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new UserAlreadyExistsException(request.email());
        }

        return toResponse(savedUser);
    }

    @Transactional(readOnly = true)
    public UserResponse getUser(UUID userId) {
        return toResponse(find(userId));
    }

    @Transactional
    public UserResponse changeLocale(UUID userId, ChangeLocaleRequest request) {
        User user = find(userId);
        user.changeLocale(parseLocale(request.locale()));
        return toResponse(user);
    }

    private User find(UUID userId) {
        return userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }

    private static AppLocale parseLocale(String code) {
        AppLocale locale;
        try {
            locale = AppLocale.fromCode(code);
        } catch (IllegalArgumentException e) {
            throw new UnsupportedLocaleException(code);
        }
        if (!locale.isUserFacing()) {
            throw new UnsupportedLocaleException(code);
        }
        return locale;
    }

    private static UserResponse toResponse(User user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getLocale().code()
        );
    }
}
