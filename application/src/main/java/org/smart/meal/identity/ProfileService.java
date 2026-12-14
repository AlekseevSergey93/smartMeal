package org.smart.meal.identity;

import org.smart.meal.identity.domain.DailyTarget;
import org.smart.meal.identity.domain.DailyTargetRepository;
import org.smart.meal.identity.domain.UserProfile;
import org.smart.meal.identity.domain.UserProfileRepository;
import org.smart.meal.identity.domain.UserRepository;
import org.smart.meal.identity.domain.WeightRecordRepository;
import org.smart.meal.nutrition.DailyTargetCalculator;
import org.smart.meal.nutrition.NutritionTarget;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Profile, goal, weight history and the daily nutrition target. Saving the profile records the weight
 * of the day and recalculates the target unless it was set manually.
 */
@Service
public class ProfileService {

    /** Mifflin–St Jeor is meant for adolescents and adults. */
    static final int MIN_AGE = 14;
    static final int MAX_AGE = 120;

    private final UserRepository users;
    private final UserProfileRepository profiles;
    private final DailyTargetRepository targets;
    private final WeightRecordRepository weights;
    private final DailyTargetCalculator calculator;

    public ProfileService(UserRepository users, UserProfileRepository profiles, DailyTargetRepository targets,
                          WeightRecordRepository weights, DailyTargetCalculator calculator) {
        this.users = users;
        this.profiles = profiles;
        this.targets = targets;
        this.weights = weights;
        this.calculator = calculator;
    }

    @Transactional(readOnly = true)
    public ProfileResponse getProfile(UUID userId) {
        return toResponse(findProfile(userId), LocalDate.now());
    }

    @Transactional
    public ProfileResponse updateProfile(UUID userId, ProfileRequest request) {
        LocalDate today = LocalDate.now();
        requireUser(userId);
        validateAge(request.birthDate(), today);

        UserProfile profile = profiles.findById(userId).orElseGet(() -> new UserProfile(userId));
        boolean weightChanged = profile.getWeightKg() == null
                || profile.getWeightKg().compareTo(request.weightKg()) != 0;
        profile.update(request.sex(), request.birthDate(), request.heightCm(), request.weightKg(),
                request.activityLevel(), request.goal());
        profiles.save(profile);

        if (weightChanged) {
            weights.upsert(userId, today, request.weightKg());
        }

        NutritionTarget calculated = calculator.calculate(profile.toBodyProfile(today));
        targets.findById(userId).ifPresentOrElse(
                target -> target.applyCalculated(calculated),
                () -> targets.save(DailyTarget.calculated(userId, calculated)));

        return toResponse(profile, today);
    }

    @Transactional(readOnly = true)
    public DailyTargetResponse getDailyTarget(UUID userId) {
        return targets.findById(userId)
                .map(ProfileService::toResponse)
                .orElseThrow(() -> new ProfileNotFoundException(
                        "Daily target is not set: fill in the profile or set the target manually"));
    }

    /** Sets the target manually: it is kept until {@link #resetDailyTarget reset}. */
    @Transactional
    public DailyTargetResponse overrideDailyTarget(UUID userId, DailyTargetRequest request) {
        requireUser(userId);
        NutritionTarget manual = new NutritionTarget(request.kcal(), request.protein(), request.fat(), request.carbs());
        DailyTarget target = targets.findById(userId)
                .map(existing -> {
                    existing.override(manual);
                    return existing;
                })
                .orElseGet(() -> targets.save(DailyTarget.manual(userId, manual)));
        return toResponse(target);
    }

    /** Drops the manual target: recalculates it from the profile, or removes it when there is no profile. */
    @Transactional
    public void resetDailyTarget(UUID userId) {
        requireUser(userId);
        Optional<DailyTarget> target = targets.findById(userId);
        if (target.isEmpty()) {
            return;
        }
        profiles.findById(userId).ifPresentOrElse(
                profile -> target.get().resetTo(calculator.calculate(profile.toBodyProfile(LocalDate.now()))),
                () -> targets.delete(target.get()));
    }

    @Transactional(readOnly = true)
    public List<WeightEntry> weightHistory(UUID userId) {
        requireUser(userId);
        return weights.findByUserIdOrderByDateAsc(userId).stream()
                .map(w -> new WeightEntry(w.getDate(), w.getWeightKg()))
                .toList();
    }

    private UserProfile findProfile(UUID userId) {
        return profiles.findById(userId)
                .orElseThrow(() -> new ProfileNotFoundException("Profile is not filled in"));
    }

    private void requireUser(UUID userId) {
        if (!users.existsById(userId)) {
            throw new UserNotFoundException(userId);
        }
    }

    private static void validateAge(LocalDate birthDate, LocalDate today) {
        int age = Period.between(birthDate, today).getYears();
        if (age < MIN_AGE || age > MAX_AGE) {
            throw new InvalidProfileException("Age must be between " + MIN_AGE + " and " + MAX_AGE + " years");
        }
    }

    private static ProfileResponse toResponse(UserProfile profile, LocalDate today) {
        return new ProfileResponse(profile.getSex(), profile.getBirthDate(), profile.ageAt(today),
                profile.getHeightCm(), profile.getWeightKg(), profile.getActivityLevel(), profile.getGoal());
    }

    private static DailyTargetResponse toResponse(DailyTarget target) {
        return new DailyTargetResponse(target.getKcal(), target.getProtein(), target.getFat(), target.getCarbs(),
                target.isManual());
    }
}
