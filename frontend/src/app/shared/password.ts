import { ValidatorFn } from '@angular/forms';

export const PASSWORD_HINT = 'At least 12 characters and at most 72 bytes.';

/** BCrypt reads 72 bytes at most, so the server refuses longer passwords. */
export const passwordRules: ValidatorFn = ({ value }) => {
  const text = String(value ?? '');
  return text.length >= 12 && new TextEncoder().encode(text).length <= 72
    ? null
    : { password: true };
};
