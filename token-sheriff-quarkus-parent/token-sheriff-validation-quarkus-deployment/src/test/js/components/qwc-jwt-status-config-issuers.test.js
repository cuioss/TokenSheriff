/**
 * Tests of the Issuers section of the real status component: the settings of an issuer that decide
 * on the kind of a token. Unlike qwc-jwt-status-config.test.js, which runs a simplified copy, this
 * file loads the component the Dev UI serves.
 */

import { QwcJwtStatusConfig } from '../../../main/resources/dev-ui/qwc-jwt-status-config.js';

const ISSUER = 'https://issuer.example.com';

/**
 * Renders the Issuers section of the real component for one issuer.
 *
 * @param {object} configIssuer the issuer's entry in the configuration the service returns
 * @returns {string} the markup of the section
 */
const renderIssuers = configIssuer => {
  const component = new QwcJwtStatusConfig();
  component._jwksStatus = {
    status: 'CONFIGURED',
    issuers: [
      {
        name: ISSUER,
        issuerUri: ISSUER,
        jwksUri: 'configured',
        loaderStatus: 'OK',
        lastRefresh: 'now',
      },
    ],
  };
  component._configuration = { issuers: { [ISSUER]: configIssuer } };
  return component._renderIssuers();
};

/**
 * Finds the value an issuer card shows under a label.
 *
 * @param {string} markup the markup of the Issuers section
 * @param {string} testId the test id of the value
 * @returns {{className: string, text: string}} the classes and the text of the value
 */
const detailOf = (markup, testId) => {
  const pattern = new RegExp(
    String.raw`<div\s+class="([^"]*)"\s+data-testid="${testId}"\s*>([^<]*)</div>`
  );
  const match = pattern.exec(markup);
  expect(match).not.toBeNull();
  return { className: match[1].trim(), text: match[2].trim() };
};

describe('QwcJwtStatusConfig issuer settings that decide on the kind of a token', () => {
  it('is the component the Dev UI serves', () => {
    expect(QwcJwtStatusConfig.name).toBe('QwcJwtStatusConfig');
    expect(typeof QwcJwtStatusConfig.prototype._renderIssuers).toBe('function');
  });

  describe('with the checks in force', () => {
    let markup;

    beforeEach(() => {
      markup = renderIssuers({
        sharedTokenAudienceAllowed: false,
        accessTokenRequiredClaims: 'scope, client_id',
        audienceValidationDisabled: false,
      });
    });

    it('shows the labels of the three settings', () => {
      expect(markup).toContain('Shared Token Audience');
      expect(markup).toContain('Access Token Required Claims');
      expect(markup).toContain('Expected Audience');
    });

    it('shows that the kinds of token share no audience', () => {
      expect(detailOf(markup, 'issuer-shared-token-audience')).toEqual({
        className: 'detail-value',
        text: 'not allowed',
      });
    });

    it('shows the claims required of an access token', () => {
      expect(detailOf(markup, 'issuer-access-token-required-claims')).toEqual({
        className: 'detail-value',
        text: 'scope, client_id',
      });
    });

    it('shows that every kind of token needs an expected audience', () => {
      expect(detailOf(markup, 'issuer-audience-required')).toEqual({
        className: 'detail-value',
        text: 'required',
      });
    });
  });

  describe('with the checks switched off', () => {
    let markup;

    beforeEach(() => {
      markup = renderIssuers({
        sharedTokenAudienceAllowed: true,
        accessTokenRequiredClaims: null,
        audienceValidationDisabled: true,
      });
    });

    it('marks a shared audience as a switched-off check', () => {
      expect(detailOf(markup, 'issuer-shared-token-audience')).toEqual({
        className: 'detail-value check-off',
        text: 'allowed',
      });
    });

    it('shows that no claim is required of an access token', () => {
      expect(detailOf(markup, 'issuer-access-token-required-claims')).toEqual({
        className: 'detail-value null',
        text: 'not set',
      });
    });

    it('marks an audience that may be left out as a switched-off check, and does not call a set list disabled', () => {
      expect(detailOf(markup, 'issuer-audience-required')).toEqual({
        className: 'detail-value check-off',
        text: 'not required',
      });
      expect(markup).not.toContain('disabled');
    });
  });

  describe('for an issuer the configuration does not describe', () => {
    it('shows the settings as not set and marks no check as switched off', () => {
      const markup = renderIssuers(undefined);

      expect(detailOf(markup, 'issuer-shared-token-audience')).toEqual({
        className: 'detail-value null',
        text: 'not set',
      });
      expect(detailOf(markup, 'issuer-audience-required')).toEqual({
        className: 'detail-value null',
        text: 'not set',
      });
      expect(markup).not.toContain('check-off');
      expect(markup).not.toContain('undefined');
    });
  });

  describe('styles', () => {
    it('give a switched-off check a style of its own', () => {
      expect(QwcJwtStatusConfig.styles).toContain('.detail-value.check-off');
    });
  });
});
