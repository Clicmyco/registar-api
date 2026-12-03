package com.hsis.registrarapi.service;

import com.hsis.registrarapi.dto.ChangePasswordRequest;
import com.hsis.registrarapi.dto.UpdateProfileRequest;
import com.hsis.registrarapi.dto.UserLoginDto;
import com.hsis.registrarapi.dto.UserProfileDto;
import com.hsis.registrarapi.dto.UserRegistrationDto;
import com.hsis.registrarapi.entity.AcademicTerm;
import com.hsis.registrarapi.entity.Role;
import com.hsis.registrarapi.entity.User;
import com.hsis.registrarapi.repository.AcademicTermRepository;
import com.hsis.registrarapi.repository.RoleRepository;
import com.hsis.registrarapi.repository.UserRepository;
import com.hsis.registrarapi.security.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class UserService {

    private static final int MAX_STUDENTS_PER_COHORT = 50;
    private static final Pattern YEAR_PATTERN = Pattern.compile("(20\\d{2})");

    private static final Map<String, Set<String>> ALLOWED_PROGRAM_DEPARTMENTS = Map.of(
            "UG", Set.of("SE", "CS"),
            "PG", Set.of("CYS", "IS", "CS")
    );

    private final JwtUtil jwtUtil;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;

    @Autowired(required = false)
    private AcademicTermRepository academicTermRepository;

    public UserService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            PasswordEncoder passwordEncoder,
            JwtUtil jwtUtil,
            EmailService emailService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.emailService = emailService;
    }

    @Transactional
    public User registerUser(UserRegistrationDto registrationData) {
        AcademicTerm activeTerm = academicTermRepository != null
                ? academicTermRepository.findByActiveTrue().orElse(null)
                : null;

        if (activeTerm != null && !activeTerm.isNewIntakeOpen()) {
            throw new RuntimeException(
                    "New student registration is closed during " + activeTerm.getName()
                    + " (Cycle 2: Returning Students Only). Newcomer intake opens at the start of the academic year."
            );
        }

        Optional<User> existingUser = userRepository.findByEmail(registrationData.getEmail());
        if (existingUser.isPresent()) {
            throw new RuntimeException("A user with this email already exists!");
        }

        if (registrationData.getFirstName() == null || registrationData.getFirstName().isBlank() ||
            registrationData.getLastName() == null || registrationData.getLastName().isBlank()) {
            throw new RuntimeException("First name and last name are required.");
        }

        String level = (registrationData.getDegreeLevel() != null && !registrationData.getDegreeLevel().isBlank())
                ? registrationData.getDegreeLevel().trim().toUpperCase()
                : "UG";
        String dept = (registrationData.getDepartmentCode() != null && !registrationData.getDepartmentCode().isBlank())
                ? registrationData.getDepartmentCode().trim().toUpperCase()
                : "CS";

        Set<String> validDepts = ALLOWED_PROGRAM_DEPARTMENTS.get(level);
        if (validDepts == null) {
            throw new RuntimeException("Invalid degree level '" + level + "'. Allowed values: UG, PG.");
        }
        if (!validDepts.contains(dept)) {
            throw new RuntimeException(
                    "Department '" + dept + "' is not offered under " + level
                    + ". Allowed departments for " + level + ": " + String.join(", ", validDepts) + "."
            );
        }

        User newUser = new User();
        newUser.setEmail(registrationData.getEmail().trim());
        newUser.setPasswordHash(passwordEncoder.encode(registrationData.getPassword()));

        Role studentRole = roleRepository.findByName("ROLE_STUDENT")
                .orElseGet(() -> {
                    Role newRole = new Role();
                    newRole.setName("ROLE_STUDENT");
                    return roleRepository.save(newRole);
                });

        newUser.getRoles().add(studentRole);
        newUser.setFirstName(registrationData.getFirstName().trim());
        newUser.setMiddleName(
                registrationData.getMiddleName() != null ? registrationData.getMiddleName().trim() : ""
        );
        newUser.setLastName(registrationData.getLastName().trim());
        newUser.setDegreeLevel(level);
        newUser.setDepartmentCode(dept);
        newUser.setBatch(generateNextIntakeBatch(level, dept, activeTerm));

        return userRepository.save(newUser);
    }

    private String generateNextIntakeBatch(String level, String dept, AcademicTerm activeTerm) {
        int intakeYear = resolveIntakeYear(activeTerm);
        String basePrefix = level + "-" + dept + "-" + intakeYear + "-";

        List<User> allUsers = userRepository.findAll();
        for (char section = 'A'; section <= 'Z'; section++) {
            String candidateBatch = basePrefix + section;
            long countInSection = allUsers.stream()
                    .filter(u -> u.getBatch() != null && candidateBatch.equalsIgnoreCase(u.getBatch().trim()))
                    .count();
            if (countInSection < MAX_STUDENTS_PER_COHORT) {
                return candidateBatch;
            }
        }
        return basePrefix + "Z";
    }

    private int resolveIntakeYear(AcademicTerm activeTerm) {
        if (activeTerm != null && activeTerm.getCode() != null) {
            Matcher matcher = YEAR_PATTERN.matcher(activeTerm.getCode());
            if (matcher.find()) {
                return Integer.parseInt(matcher.group(1));
            }
        }
        return LocalDate.now().getYear();
    }

    public String loginUser(UserLoginDto loginData) {
        User existingUser = userRepository.findByEmail(loginData.getEmail())
                .orElseThrow(() -> new RuntimeException("Invalid email or password"));

        if (!passwordEncoder.matches(loginData.getPassword(), existingUser.getPasswordHash())) {
            throw new RuntimeException("Invalid email or password");
        }

        if (!existingUser.isActive()) {
            throw new RuntimeException("Your account has been deactivated. Please contact an administrator.");
        }

        List<String> roleNames = existingUser.getRoles().stream()
                .map(Role::getName)
                .collect(Collectors.toList());

        return jwtUtil.generateToken(existingUser.getEmail(), roleNames, existingUser.getFullName());
    }

    public void requestPasswordReset(String email) {
        User existingUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("No account found with that email address."));

        SecureRandom random = new SecureRandom();
        String code = String.valueOf(100000 + random.nextInt(900000));

        existingUser.setResetCode(code);
        existingUser.setResetCodeExpiry(LocalDateTime.now().plusMinutes(15));
        userRepository.save(existingUser);

        emailService.sendPasswordResetCode(existingUser.getEmail(), code);
    }

    public void resetPassword(String email, String code, String newPassword) {
        User existingUser = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("No account found with that email address."));

        if (existingUser.getResetCode() == null || !existingUser.getResetCode().equals(code)) {
            throw new RuntimeException("Invalid confirmation code.");
        }

        if (existingUser.getResetCodeExpiry() == null || existingUser.getResetCodeExpiry().isBefore(LocalDateTime.now())) {
            throw new RuntimeException("Confirmation code has expired. Please request a new one.");
        }

        if (newPassword == null || newPassword.length() < 6) {
            throw new RuntimeException("New password must be at least 6 characters long.");
        }

        existingUser.setPasswordHash(passwordEncoder.encode(newPassword));
        existingUser.setResetCode(null);
        existingUser.setResetCodeExpiry(null);
        userRepository.save(existingUser);
    }

    @Transactional(readOnly = true)
    public UserProfileDto getUserProfile(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User account not found."));

        List<String> roleNames = user.getRoles().stream()
                .map(Role::getName)
                .toList();

        return new UserProfileDto(
                user.getId(),
                user.getEmail(),
                user.getFirstName(),
                user.getMiddleName(),
                user.getLastName(),
                user.getFullName(),
                roleNames,
                null,
                user.getBatch()
        );
    }

    @Transactional
    public UserProfileDto updateUserProfile(String email, UpdateProfileRequest request) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User account not found."));

        if (request.firstName() == null || request.firstName().isBlank() ||
            request.lastName() == null || request.lastName().isBlank()) {
            throw new RuntimeException("First name and last name are required.");
        }

        user.setFirstName(request.firstName().trim());
        user.setMiddleName(request.middleName() != null ? request.middleName().trim() : "");
        user.setLastName(request.lastName().trim());

        User saved = userRepository.save(user);

        List<String> roleNames = saved.getRoles().stream()
                .map(Role::getName)
                .toList();

        String refreshedToken = jwtUtil.generateToken(
                saved.getEmail(),
                roleNames,
                saved.getFullName()
        );

        return new UserProfileDto(
                saved.getId(),
                saved.getEmail(),
                saved.getFirstName(),
                saved.getMiddleName(),
                saved.getLastName(),
                saved.getFullName(),
                roleNames,
                refreshedToken,
                saved.getBatch()
        );
    }

    @Transactional
    public void changePassword(String email, ChangePasswordRequest request) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new RuntimeException("User account not found."));

        if (request.currentPassword() == null || request.currentPassword().isBlank()) {
            throw new RuntimeException("Current password is required.");
        }

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new RuntimeException("Current password is incorrect.");
        }

        if (request.newPassword() == null || request.newPassword().length() < 6) {
            throw new RuntimeException("New password must be at least 6 characters long.");
        }

        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new RuntimeException("New password must be different from your current password.");
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
    }
}