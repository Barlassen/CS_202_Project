package marketlab.service;

/** The fields of the sign-up form. Only those of the chosen role are used. */
public record NewAccount(Role role, String fullName, String email,
                         String title, Integer departmentId,
                         String licenseNo, Integer vehicleId) {
}
