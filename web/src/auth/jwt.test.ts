import { describe, expect, it } from 'vitest';
import { rolesOf } from './jwt';

const token = (payload: object) =>
  `h.${btoa(JSON.stringify(payload)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')}.s`;

describe('rolesOf', () => {
  it('reads the roles claim', () => {
    expect(rolesOf(token({ sub: '1', roles: ['USER', 'ADMIN'] }))).toEqual(['USER', 'ADMIN']);
  });

  it('returns no roles for a token without the claim or a malformed one', () => {
    expect(rolesOf(token({ sub: '1' }))).toEqual([]);
    expect(rolesOf('garbage')).toEqual([]);
  });
});
