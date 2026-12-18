import type { FormFieldError, FormFieldState } from "keycloakify/login/lib/useUserProfileForm";
import type { KcContext } from "../KcContext";
import type { AuthLocale } from "./authLocale";
import type { I18n } from "../i18n";

type Attribute = FormFieldState["attribute"];
type PasswordPolicies = Extract<KcContext, { pageId: "register.ftl" }>["passwordPolicies"];

export const enAuthMessages = {
  brand: {
    title: "UTM SYSTEM",
    subtitle: "Unmanned Traffic Management",
    languageSwitchAria: "Select language",
    langEn: "EN",
    langVi: "VI",
  },
  login: {
    docTitle: "Sign in | UTM System",
    title: "Sign in",
    subtitle: "Sign in to access UTM operations backoffice",
    usernameLabel: "Username",
    emailLabel: "Email",
    usernameOrEmailLabel: "Username or email",
    usernamePlaceholder: "Enter username",
    emailPlaceholder: "name@company.com",
    usernameOrEmailPlaceholder: "name@company.com or username",
    passwordLabel: "Password",
    passwordPlaceholder: "Enter your password",
    forgotPassword: "Forgot password?",
    rememberMe: "Remember me",
    submit: "Sign in",
    submitting: "Signing in...",
    noAccount: "Don't have an account?",
    createAccount: "Create account",
    showPassword: "Show password",
    hidePassword: "Hide password",
  },
  register: {
    docTitle: "Create account | UTM System",
    title: "Create account",
    subtitle: "Register an operator account for UTM airspace access",
    submit: "Create account",
    submitting: "Creating account...",
    alreadyHaveAccount: "Already have an account?",
    signIn: "Sign in",
    optionalTag: "(Optional)",
    selectPlaceholder: "Select an option",
    termsTitle: "Terms and conditions",
    termsAccept: "I agree to the terms and conditions",
    termsRequired: "Please accept the terms and conditions.",
    fields: {
      firstName: { label: "First name", placeholder: "Given name" },
      lastName: { label: "Last name", placeholder: "Family name" },
      username: { label: "Username", placeholder: "pilot_username" },
      email: { label: "Email", placeholder: "name@company.com" },
      pilotLicense: { label: "Pilot license", placeholder: "e.g. VN-RPAS-00123" },
      password: { label: "Password", placeholder: "Create a strong password" },
      passwordConfirm: { label: "Confirm password", placeholder: "Re-enter your password" },
    },
    passwordPolicy: {
      minPrefix: "Minimum {min} characters",
      requirementsPrefix: "Password requirements",
      uppercase: "uppercase",
      lowercase: "lowercase",
      digit: "number",
      symbol: "symbol",
      joinSingle: "{prefix}, including {item}.",
      joinMultiple: "{prefix}, including {head}, and {tail}.",
    },
  },
  validation: {
    required: "This field is required",
    validEmail: "Please enter a valid email address",
    minChars: "Must be at least {min} characters",
    maxChars: "Must be at most {max} characters",
    rangeChars: "Must be between {min} and {max} characters",
    pattern: "Invalid format",
    selectValidOption: "Please select a valid option",
    validInteger: "Please enter a valid integer",
    minNumber: "Must be at least {min}",
    maxNumber: "Must be at most {max}",
    passwordMismatch: "Passwords do not match",
    invalidUsernameChars: "Contains invalid characters",
    invalidPersonNameChars: "Contains invalid characters",
    readOnlyField: "This field is read-only",
    passwordMinLength: "Password must be at least {min} characters",
    passwordMaxLength: "Password must be at most {max} characters",
    passwordMinDigits: "Must contain at least {min} number(s)",
    passwordMinLowerCase: "Must contain at least {min} lowercase letter(s)",
    passwordMinUpperCase: "Must contain at least {min} uppercase letter(s)",
    passwordMinSpecialChars: "Must contain at least {min} special character(s)",
    passwordNotUsername: "Password must not match your username",
    passwordNotContainsUsername: "Password must not contain your username",
    passwordNotEmail: "Password must not match your email address",
    passwordPatternMismatch: "Password does not meet complexity requirements",
    passwordHistory: "Cannot reuse any of your last {count} passwords",
    passwordGeneric: "Password does not meet security requirements",
  },
  serverErrors: {
    invalidCredentials: "Invalid username or password.",
    invalidUsername: "Invalid username.",
    invalidUsernameOrEmail: "Invalid username or email.",
    invalidPassword: "Invalid password.",
    invalidExistingPassword: "Invalid existing password.",
    passwordBlacklisted: "Password is not allowed. Choose a different password.",
    accountDisabled: "Account is disabled. Contact your administrator.",
    accountTemporarilyDisabled:
      "Account is temporarily locked. Contact your administrator or try again later.",
    loginTimeout: "Login attempt timed out. Please sign in again.",
    expiredCode: "Session expired. Please sign in again.",
    expiredAction: "Action expired. Please continue signing in.",
    expiredActionSessionExists: "Action expired. Please start again.",
    tooManySessions: "Too many active sessions. Please try again later.",
    reauthenticate: "Please sign in again to continue.",
    authenticateStrong: "Strong authentication is required to continue.",
    usernameExists: "Username already exists.",
    emailExists: "Email address is already registered.",
    registrationDisabled: "Account registration is currently disabled.",
    cookieNotFound: "Cookies must be enabled in your browser to sign in.",
    invalidRecaptcha: "Verification check failed. Please try again.",
    invalidCode: "Session is invalid. Please sign in again through the application.",
    readOnlyUsername: "Username cannot be changed.",
    missingFirstName: "This field is required",
    missingLastName: "This field is required",
    missingEmail: "This field is required",
    missingUsername: "This field is required",
    missingPassword: "This field is required",
    alreadyLoggedIn: "You are already signed in.",
    loggedOut: "Signed out successfully.",
  },
};

export const viAuthMessages: typeof enAuthMessages = {
  brand: {
    title: "UTM SYSTEM",
    subtitle: "Hệ thống quản lý không lưu UAV",
    languageSwitchAria: "Chọn ngôn ngữ",
    langEn: "EN",
    langVi: "VI",
  },
  login: {
    docTitle: "Đăng nhập | UTM System",
    title: "Đăng nhập",
    subtitle: "Đăng nhập để truy cập hệ thống điều hành UTM",
    usernameLabel: "Tên đăng nhập",
    emailLabel: "Email",
    usernameOrEmailLabel: "Tên đăng nhập hoặc email",
    usernamePlaceholder: "Nhập tên đăng nhập",
    emailPlaceholder: "name@company.com",
    usernameOrEmailPlaceholder: "name@company.com hoặc tên đăng nhập",
    passwordLabel: "Mật khẩu",
    passwordPlaceholder: "Nhập mật khẩu",
    forgotPassword: "Quên mật khẩu?",
    rememberMe: "Ghi nhớ đăng nhập",
    submit: "Đăng nhập",
    submitting: "Đang đăng nhập...",
    noAccount: "Chưa có tài khoản?",
    createAccount: "Tạo tài khoản",
    showPassword: "Hiện mật khẩu",
    hidePassword: "Ẩn mật khẩu",
  },
  register: {
    docTitle: "Tạo tài khoản | UTM System",
    title: "Tạo tài khoản",
    subtitle: "Đăng ký tài khoản vận hành để truy cập hệ thống không phận UTM",
    submit: "Tạo tài khoản",
    submitting: "Đang tạo tài khoản...",
    alreadyHaveAccount: "Đã có tài khoản?",
    signIn: "Đăng nhập",
    optionalTag: "(Tùy chọn)",
    selectPlaceholder: "Chọn một tùy chọn",
    termsTitle: "Điều khoản và điều kiện",
    termsAccept: "Tôi đồng ý với điều khoản và điều kiện sử dụng",
    termsRequired: "Vui lòng đồng ý với điều khoản và điều kiện.",
    fields: {
      firstName: { label: "Tên", placeholder: "Nhập tên" },
      lastName: { label: "Họ", placeholder: "Nhập họ" },
      username: { label: "Tên đăng nhập", placeholder: "pilot_username" },
      email: { label: "Email", placeholder: "name@company.com" },
      pilotLicense: { label: "Giấy phép phi công", placeholder: "VD: VN-RPAS-00123" },
      password: { label: "Mật khẩu", placeholder: "Tạo mật khẩu mạnh" },
      passwordConfirm: { label: "Xác nhận mật khẩu", placeholder: "Nhập lại mật khẩu" },
    },
    passwordPolicy: {
      minPrefix: "Tối thiểu {min} ký tự",
      requirementsPrefix: "Yêu cầu mật khẩu",
      uppercase: "chữ hoa",
      lowercase: "chữ thường",
      digit: "chữ số",
      symbol: "ký tự đặc biệt",
      joinSingle: "{prefix}, gồm {item}.",
      joinMultiple: "{prefix}, gồm {head} và {tail}.",
    },
  },
  validation: {
    required: "Trường này là bắt buộc",
    validEmail: "Vui lòng nhập địa chỉ email hợp lệ",
    minChars: "Tối thiểu {min} ký tự",
    maxChars: "Tối đa {max} ký tự",
    rangeChars: "Phải từ {min} đến {max} ký tự",
    pattern: "Định dạng không hợp lệ",
    selectValidOption: "Vui lòng chọn tùy chọn hợp lệ",
    validInteger: "Vui lòng nhập số nguyên hợp lệ",
    minNumber: "Giá trị tối thiểu là {min}",
    maxNumber: "Giá trị tối đa là {max}",
    passwordMismatch: "Mật khẩu xác nhận không khớp",
    invalidUsernameChars: "Chứa ký tự không hợp lệ",
    invalidPersonNameChars: "Chứa ký tự không hợp lệ",
    readOnlyField: "Trường này chỉ được phép đọc",
    passwordMinLength: "Mật khẩu phải có tối thiểu {min} ký tự",
    passwordMaxLength: "Mật khẩu tối đa {max} ký tự",
    passwordMinDigits: "Phải chứa ít nhất {min} chữ số",
    passwordMinLowerCase: "Phải chứa ít nhất {min} chữ thường",
    passwordMinUpperCase: "Phải chứa ít nhất {min} chữ hoa",
    passwordMinSpecialChars: "Phải chứa ít nhất {min} ký tự đặc biệt",
    passwordNotUsername: "Mật khẩu không được trùng tên đăng nhập",
    passwordNotContainsUsername: "Mật khẩu không được chứa tên đăng nhập",
    passwordNotEmail: "Mật khẩu không được trùng địa chỉ email",
    passwordPatternMismatch: "Mật khẩu chưa đáp ứng định dạng bắt buộc",
    passwordHistory: "Không được trùng {count} mật khẩu gần nhất",
    passwordGeneric: "Mật khẩu chưa đáp ứng yêu cầu bảo mật",
  },
  serverErrors: {
    invalidCredentials: "Tên đăng nhập hoặc mật khẩu không chính xác.",
    invalidUsername: "Tên đăng nhập không hợp lệ.",
    invalidUsernameOrEmail: "Tên đăng nhập hoặc email không hợp lệ.",
    invalidPassword: "Mật khẩu không hợp lệ.",
    invalidExistingPassword: "Mật khẩu hiện tại không chính xác.",
    passwordBlacklisted: "Mật khẩu không được phép sử dụng. Vui lòng chọn mật khẩu khác.",
    accountDisabled: "Tài khoản đã bị vô hiệu hóa. Vui lòng liên hệ quản trị viên.",
    accountTemporarilyDisabled:
      "Tài khoản đang bị tạm khóa. Vui lòng liên hệ quản trị viên hoặc thử lại sau.",
    loginTimeout: "Phiên đăng nhập đã hết thời gian chờ. Vui lòng đăng nhập lại.",
    expiredCode: "Phiên làm việc đã hết hạn. Vui lòng đăng nhập lại.",
    expiredAction: "Thao tác đã hết hạn. Vui lòng tiếp tục đăng nhập.",
    expiredActionSessionExists: "Thao tác đã hết hạn. Vui lòng thực hiện lại từ đầu.",
    tooManySessions: "Có quá nhiều phiên đăng nhập đang hoạt động. Vui lòng thử lại sau.",
    reauthenticate: "Vui lòng xác thực lại để tiếp tục.",
    authenticateStrong: "Yêu cầu xác thực tăng cường để tiếp tục.",
    usernameExists: "Tên đăng nhập đã tồn tại.",
    emailExists: "Địa chỉ email đã được sử dụng.",
    registrationDisabled: "Tính năng đăng ký tài khoản hiện đang tắt.",
    cookieNotFound: "Trình duyệt cần bật cookie để tiếp tục đăng nhập.",
    invalidRecaptcha: "Xác minh bảo mật thất bại. Vui lòng thử lại.",
    invalidCode: "Phiên xác thực không hợp lệ. Vui lòng đăng nhập lại từ ứng dụng.",
    readOnlyUsername: "Không thể thay đổi tên đăng nhập.",
    missingFirstName: "Trường này là bắt buộc",
    missingLastName: "Trường này là bắt buộc",
    missingEmail: "Trường này là bắt buộc",
    missingUsername: "Trường này là bắt buộc",
    missingPassword: "Trường này là bắt buộc",
    alreadyLoggedIn: "Bạn đã đăng nhập.",
    loggedOut: "Đã đăng xuất thành công.",
  },
};

export type AuthMessages = typeof enAuthMessages;

export function getAuthMessages(locale: AuthLocale): AuthMessages {
  return locale === "vi" ? viAuthMessages : enAuthMessages;
}

export function interpolate(
  template: string,
  params: Record<string, string | number>
): string {
  return Object.entries(params).reduce(
    (acc, [key, val]) => acc.replace(new RegExp(`\\{${key}\\}`, "g"), String(val)),
    template
  );
}

const NAMED_HTML_ENTITIES: Record<string, string> = {
  amp: "&",
  lt: "<",
  gt: ">",
  quot: '"',
  apos: "'",
  nbsp: " ",
};

export function decodeHtmlEntities(input: string): string {
  if (!input.includes("&")) return input;
  return input
    .replace(/&#x([0-9a-f]+);/gi, (_, hex: string) => {
      const code = Number.parseInt(hex, 16);
      return Number.isFinite(code) ? String.fromCodePoint(code) : _;
    })
    .replace(/&#([0-9]+);/g, (_, dec: string) => {
      const code = Number.parseInt(dec, 10);
      return Number.isFinite(code) ? String.fromCodePoint(code) : _;
    })
    .replace(/&([a-z]+);/gi, (match, name: string) => {
      return NAMED_HTML_ENTITIES[name.toLowerCase()] ?? match;
    });
}

function normalizeSentence(input: string): string {
  return decodeHtmlEntities(input)
    .replace(/<[^>]+>/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

export function isCombinedCredentialError(raw?: string): boolean {
  if (!raw) return false;
  const normalized = normalizeSentence(raw).toLowerCase();
  return (
    normalized.includes("invalid username or password") ||
    normalized.includes("tên đăng nhập hoặc mật khẩu")
  );
}

export function translateServerMessage(
  raw: string,
  locale: AuthLocale
): { text: string; isHtml: boolean } {
  const m = getAuthMessages(locale);
  const decoded = decodeHtmlEntities(raw).trim();
  const normalized = normalizeSentence(decoded);
  const lower = normalized.toLowerCase();

  const exactMatchers: Array<[RegExp, string]> = [
    [/^invalid username or password\.?$/i, m.serverErrors.invalidCredentials],
    [/^invalid username\.?$/i, m.serverErrors.invalidUsername],
    [/^invalid username or email\.?$/i, m.serverErrors.invalidUsernameOrEmail],
    [/^invalid password\.?$/i, m.serverErrors.invalidPassword],
    [/^invalid existing password\.?$/i, m.serverErrors.invalidExistingPassword],
    [/^invalid password: password is blacklisted\.?$/i, m.serverErrors.passwordBlacklisted],
    [/^invalid email address\.?$/i, m.validation.validEmail],
    [/^account is disabled.*$/i, m.serverErrors.accountDisabled],
    [/^account is temporarily disabled.*$/i, m.serverErrors.accountTemporarilyDisabled],
    [/^your login attempt timed out.*$/i, m.serverErrors.loginTimeout],
    [/^login timeout\. please sign in again\.?$/i, m.serverErrors.expiredCode],
    [/^action expired\. please continue.*$/i, m.serverErrors.expiredAction],
    [/^action expired\. please start again\.?$/i, m.serverErrors.expiredActionSessionExists],
    [/^action expired\.?$/i, m.serverErrors.expiredAction],
    [/^this page is no longer valid.*$/i, m.serverErrors.expiredCode],
    [/^there are too many sessions\.?$/i, m.serverErrors.tooManySessions],
    [/^please re-authenticate to continue\.?$/i, m.serverErrors.reauthenticate],
    [/^strong authentication required to continue\.?$/i, m.serverErrors.authenticateStrong],
    [/^username already exists\.?$/i, m.serverErrors.usernameExists],
    [/^email already exists\.?$/i, m.serverErrors.emailExists],
    [/^registration not allowed\.?$/i, m.serverErrors.registrationDisabled],
    [/^cookie not found.*$/i, m.serverErrors.cookieNotFound],
    [/^invalid recaptcha\.?$/i, m.serverErrors.invalidRecaptcha],
    [/^an error occurred, please login again.*$/i, m.serverErrors.invalidCode],
    [/^you can't update your username as it is read-only\.?$/i, m.serverErrors.readOnlyUsername],
    [/^please specify first name\.?$/i, m.serverErrors.missingFirstName],
    [/^please specify last name\.?$/i, m.serverErrors.missingLastName],
    [/^please specify email\.?$/i, m.serverErrors.missingEmail],
    [/^please specify username\.?$/i, m.serverErrors.missingUsername],
    [/^please specify password\.?$/i, m.serverErrors.missingPassword],
    [/^please specify (this field|value)\.?$/i, m.validation.required],
    [/^passwords (don't|do not) match\.?$/i, m.validation.passwordMismatch],
    [/^password confirmation (doesn't|does not) match\.?$/i, m.validation.passwordMismatch],
    [/^you must agree to our terms and conditions\.?$/i, m.register.termsRequired],
    [/^value contains invalid character\.?$/i, m.validation.invalidUsernameChars],
    [/^this field is read only\.?$/i, m.validation.readOnlyField],
    [/^not a valid option\.?$/i, m.validation.selectValidOption],
    [/^must be an integer\.?$/i, m.validation.validInteger],
    [/^invalid (value|format)\.?$/i, m.validation.pattern],
    [/^you are already logged in\.?$/i, m.serverErrors.alreadyLoggedIn],
    [/^you are logged out\.?$/i, m.serverErrors.loggedOut],
    [
      /^invalid password: must not be equal to the username\.?$/i,
      m.validation.passwordNotUsername,
    ],
    [
      /^invalid password: can not contain the username\.?$/i,
      m.validation.passwordNotContainsUsername,
    ],
    [
      /^invalid password: must not be equal to the email\.?$/i,
      m.validation.passwordNotEmail,
    ],
    [
      /^invalid password: fails to match regex pattern\(s\)\.?$/i,
      m.validation.passwordPatternMismatch,
    ],
    [
      /^invalid password: new password doesn't match password policies\.?$/i,
      m.validation.passwordGeneric,
    ],
  ];

  for (const [pattern, replacement] of exactMatchers) {
    if (pattern.test(lower)) {
      return { text: replacement, isHtml: false };
    }
  }

  const minLenMatch = normalized.match(
    /^(?:invalid password: minimum length|minimal length is)\s+(\d+)\.?$/i
  );
  if (minLenMatch) {
    const isPassword = lower.startsWith("invalid password");
    return {
      text: interpolate(
        isPassword ? m.validation.passwordMinLength : m.validation.minChars,
        { min: minLenMatch[1] }
      ),
      isHtml: false,
    };
  }

  const maxLenMatch = normalized.match(
    /^(?:invalid password: maximum length|maximal length is)\s+(\d+)\.?$/i
  );
  if (maxLenMatch) {
    const isPassword = lower.startsWith("invalid password");
    return {
      text: interpolate(
        isPassword ? m.validation.passwordMaxLength : m.validation.maxChars,
        { max: maxLenMatch[1] }
      ),
      isHtml: false,
    };
  }

  const rangeLenMatch = normalized.match(
    /^length must be between\s+(\d+)\s+and\s+(\d+)\.?$/i
  );
  if (rangeLenMatch) {
    return {
      text: interpolate(m.validation.rangeChars, {
        min: rangeLenMatch[1],
        max: rangeLenMatch[2],
      }),
      isHtml: false,
    };
  }

  const digitsMatch = normalized.match(
    /^invalid password: must contain at least\s+(\d+)\s+numerical digits\.?$/i
  );
  if (digitsMatch) {
    return {
      text: interpolate(m.validation.passwordMinDigits, { min: digitsMatch[1] }),
      isHtml: false,
    };
  }

  const lowerCaseMatch = normalized.match(
    /^invalid password: must contain at least\s+(\d+)\s+lower case characters\.?$/i
  );
  if (lowerCaseMatch) {
    return {
      text: interpolate(m.validation.passwordMinLowerCase, { min: lowerCaseMatch[1] }),
      isHtml: false,
    };
  }

  const upperCaseMatch = normalized.match(
    /^invalid password: must contain at least\s+(\d+)\s+upper case characters\.?$/i
  );
  if (upperCaseMatch) {
    return {
      text: interpolate(m.validation.passwordMinUpperCase, { min: upperCaseMatch[1] }),
      isHtml: false,
    };
  }

  const specialCharsMatch = normalized.match(
    /^invalid password: must contain at least\s+(\d+)\s+special characters\.?$/i
  );
  if (specialCharsMatch) {
    return {
      text: interpolate(m.validation.passwordMinSpecialChars, { min: specialCharsMatch[1] }),
      isHtml: false,
    };
  }

  const historyMatch = normalized.match(
    /^invalid password: must not be equal to any of last\s+(\d+)\s+passwords\.?$/i
  );
  if (historyMatch) {
    return {
      text: interpolate(m.validation.passwordHistory, { count: historyMatch[1] }),
      isHtml: false,
    };
  }

  const containsHtml = /<[a-z][\s\S]*>/i.test(raw);
  return {
    text: containsHtml ? raw : decoded,
    isHtml: containsHtml,
  };
}

export function getRegisterFieldMeta(
  attribute: Attribute,
  locale: AuthLocale,
  i18n: I18n
): { label: string; placeholder: string } {
  const m = getAuthMessages(locale);
  switch (attribute.name) {
    case "firstName":
      return m.register.fields.firstName;
    case "lastName":
      return m.register.fields.lastName;
    case "username":
      return m.register.fields.username;
    case "email":
      return m.register.fields.email;
    case "pilotLicense":
      return m.register.fields.pilotLicense;
    case "password":
      return m.register.fields.password;
    case "password-confirm":
      return m.register.fields.passwordConfirm;
    default:
      return {
        label: attribute.displayName
          ? i18n.advancedMsgStr(attribute.displayName)
          : attribute.name,
        placeholder: "",
      };
  }
}

export function formatPasswordPolicyHint(
  policies: PasswordPolicies | undefined,
  locale: AuthLocale
): string | undefined {
  if (!policies) return undefined;
  const p = getAuthMessages(locale).register.passwordPolicy;

  const requirements: string[] = [];
  if (policies.upperCase) requirements.push(p.uppercase);
  if (policies.lowerCase) requirements.push(p.lowercase);
  if (policies.digits) requirements.push(p.digit);
  if (policies.specialChars) requirements.push(p.symbol);

  if (!policies.length && requirements.length === 0) return undefined;

  const prefix = policies.length
    ? interpolate(p.minPrefix, { min: policies.length })
    : p.requirementsPrefix;

  if (requirements.length === 0) return `${prefix}.`;
  if (requirements.length === 1) {
    return interpolate(p.joinSingle, { prefix, item: requirements[0] });
  }

  const head = requirements.slice(0, -1).join(", ");
  const tail = requirements[requirements.length - 1];
  return interpolate(p.joinMultiple, { prefix, head, tail });
}

export function formatUserProfileFieldError(
  err: FormFieldError,
  attribute: Attribute,
  locale: AuthLocale,
  passwordPolicies?: PasswordPolicies
): string {
  const m = getAuthMessages(locale);

  if (err.source.type === "other") {
    if (err.source.rule === "requiredField") return m.validation.required;
    if (err.source.rule === "passwordConfirmMatchesPassword") {
      return m.validation.passwordMismatch;
    }
  }

  if (err.source.type === "passwordPolicy") {
    switch (err.source.name) {
      case "length":
        return passwordPolicies?.length
          ? interpolate(m.validation.passwordMinLength, { min: passwordPolicies.length })
          : translateServerMessage(err.errorMessageStr, locale).text;
      case "maxLength":
        return passwordPolicies?.maxLength
          ? interpolate(m.validation.passwordMaxLength, { max: passwordPolicies.maxLength })
          : translateServerMessage(err.errorMessageStr, locale).text;
      case "digits":
        return passwordPolicies?.digits
          ? interpolate(m.validation.passwordMinDigits, { min: passwordPolicies.digits })
          : translateServerMessage(err.errorMessageStr, locale).text;
      case "lowerCase":
        return passwordPolicies?.lowerCase
          ? interpolate(m.validation.passwordMinLowerCase, { min: passwordPolicies.lowerCase })
          : translateServerMessage(err.errorMessageStr, locale).text;
      case "upperCase":
        return passwordPolicies?.upperCase
          ? interpolate(m.validation.passwordMinUpperCase, { min: passwordPolicies.upperCase })
          : translateServerMessage(err.errorMessageStr, locale).text;
      case "specialChars":
        return passwordPolicies?.specialChars
          ? interpolate(m.validation.passwordMinSpecialChars, {
              min: passwordPolicies.specialChars,
            })
          : translateServerMessage(err.errorMessageStr, locale).text;
      case "notUsername":
        return m.validation.passwordNotUsername;
      case "notEmail":
        return m.validation.passwordNotEmail;
    }
  }

  if (err.source.type === "validator") {
    switch (err.source.name) {
      case "email":
        return m.validation.validEmail;
      case "options":
        return m.validation.selectValidOption;
      case "length": {
        const min = attribute.validators.length?.min;
        const max = attribute.validators.length?.max;
        if (err.errorMessageStr.toLowerCase().includes("maximal") || err.errorMessageStr.toLowerCase().includes("at most")) {
          if (max !== undefined) return interpolate(m.validation.maxChars, { max });
        }
        if (err.errorMessageStr.toLowerCase().includes("minimal") || err.errorMessageStr.toLowerCase().includes("at least")) {
          if (min !== undefined) return interpolate(m.validation.minChars, { min });
        }
        break;
      }
      case "pattern": {
        const translated = translateServerMessage(err.errorMessageStr, locale);
        return translated.text === err.errorMessageStr &&
          err.errorMessageStr.startsWith("Pattern should match")
          ? m.validation.pattern
          : translated.text;
      }
      case "integer":
        return translateServerMessage(err.errorMessageStr, locale).text;
    }
  }

  return translateServerMessage(err.errorMessageStr, locale).text;
}
