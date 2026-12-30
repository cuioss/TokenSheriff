/**
 * Tests of the status and configuration page the Dev UI serves. The payloads below hold exactly the
 * keys TokenSheriffDevUIRuntimeService sends; a read of any other key fails the test (see `strict`).
 */

import { readFileSync } from 'node:fs';
import path from 'node:path';
import { QwcJwtStatusConfig } from '../../../main/resources/dev-ui/qwc-jwt-status-config.js';

/**
 * The keys each method of the service sends. A test of the runtime module holds the service to the
 * same file (TokenSheriffDevUIRuntimeServiceUnitTest), so the payloads below cannot name a key the
 * service does not send.
 */
const SERVICE_CONTRACT = JSON.parse(
  readFileSync(
    // Relative to the module directory, which is the working directory of the tests
    path.resolve(
      '..',
      'token-sheriff-validation-quarkus/src/test/resources/devui/service-contract.json'
    ),
    'utf8'
  )
);

const ISSUER = 'https://issuer.example.com';

/**
 * Wraps a payload so that reading a key the service does not send throws. A key the service sends
 * only in some states is listed with the value `undefined`.
 *
 * @param {unknown} payload a value of the payload
 * @returns {unknown} the guarded value
 */
const strict = payload => {
  if (payload === null || typeof payload !== 'object') {
    return payload;
  }
  if (Array.isArray(payload)) {
    return payload.map(entry => strict(entry));
  }
  const guarded = Object.fromEntries(
    Object.entries(payload).map(([key, value]) => [key, strict(value)])
  );
  return new Proxy(guarded, {
    get(target, name) {
      if (typeof name === 'string' && !(name in target)) {
        throw new Error(`The page reads '${name}', which the service does not send`);
      }
      return target[name];
    },
  });
};

/**
 * Fails for a key the service contract does not list. Every payload a test loads passes through
 * it, so an override cannot name a key the service does not send either.
 *
 * @param {object | null | undefined} payload a payload or one of its parts
 * @param {...string} entries the entries of the contract that list its keys
 */
const held = (payload, ...entries) => {
  const allowed = new Set(entries.flatMap(entry => SERVICE_CONTRACT[entry]));
  for (const key of Object.keys(payload ?? {})) {
    if (!allowed.has(key)) {
      throw new Error(`The payload names '${key}', which the service does not send`);
    }
  }
};

/** What getValidationStatus sends. */
const validationStatus = (overrides = {}) => ({
  enabled: true,
  validatorPresent: true,
  status: 'ACTIVE',
  statusMessage: 'JWT validation is active and ready',
  ...overrides,
});

/** What getJwksStatus sends. */
const jwksStatus = (overrides = {}) => ({
  status: 'CONFIGURED',
  issuers: [{ name: ISSUER, issuerUri: ISSUER, jwksUri: 'configured', loaderStatus: 'ok' }],
  ...overrides,
});

/** What getConfiguration sends for an observable parser configuration. */
const configuration = (overrides = {}) => ({
  enabled: true,
  parser: {
    status: undefined,
    maxTokenSize: 8192,
    maxPayloadSize: 4096,
    maxStringLength: 2048,
    clockSkewSeconds: 60,
  },
  httpJwksLoader: { sizeLimit: 8192 },
  issuers: {
    [ISSUER]: {
      issuerUri: ISSUER,
      jwksUri: 'configured',
      audience: 'https://api.example.com',
      accessTokenAudience: 'https://api.example.com',
      idTokenAudience: 'client-id',
      sharedTokenAudienceAllowed: false,
      accessTokenRequiredClaims: null,
      audienceValidationDisabled: false,
      clockSkewSeconds: 60,
      expectedTokenType: null,
      claimSubOptional: false,
      dpopEnabled: false,
    },
  },
  ...overrides,
});

/** What getConfiguration sends when no parser configuration is observable. */
const configurationWithoutParser = marker => ({
  enabled: true,
  parser: { status: marker },
  httpJwksLoader: { sizeLimit: marker },
  issuers: {},
});

/** What getHealthInfo sends. */
const healthInfo = (overrides = {}) => ({
  configurationValid: true,
  message: 'All JWT components are healthy and operational (PROPERTY_CONFIGURED)',
  healthStatus: 'UP',
  issues: [],
  ...overrides,
});

/**
 * Creates the component in the state it has after loading the given payloads.
 *
 * @param {object} payloads the answers of the four service methods
 * @returns {QwcJwtStatusConfig} the loaded component
 */
const loaded = ({
  validation = validationStatus(),
  jwks = jwksStatus(),
  config = configuration(),
  health = healthInfo(),
} = {}) => {
  held(validation, 'getValidationStatus');
  held(jwks, 'getJwksStatus');
  for (const issuer of jwks?.issuers ?? []) {
    held(issuer, 'getJwksStatus.issuer');
  }
  held(config, 'getConfiguration');
  held(config?.parser, 'getConfiguration.parser', 'getConfiguration.parserUnavailable');
  held(config?.httpJwksLoader, 'getConfiguration.httpJwksLoader');
  for (const issuer of Object.values(config?.issuers ?? {})) {
    held(issuer, 'getConfiguration.issuer');
  }
  held(health, 'getHealthInfo');

  const component = new QwcJwtStatusConfig();
  component._validationStatus = strict(validation);
  component._jwksStatus = strict(jwks);
  component._configuration = strict(config);
  component._healthInfo = strict(health);
  component._loading = false;
  return component;
};

/**
 * Finds the text of the element with a test id.
 *
 * @param {string} markup the rendered markup
 * @param {string} testId the test id
 * @returns {string} the text between the tags, trimmed
 */
const textOf = (markup, testId) => {
  const match = new RegExp(String.raw`data-testid="${testId}"[^>]*>([^<]*)<`).exec(markup);
  expect(match).not.toBeNull();
  return match[1].trim();
};

describe('the payloads of these tests', () => {
  const parserKeys = [
    ...SERVICE_CONTRACT['getConfiguration.parser'],
    ...SERVICE_CONTRACT['getConfiguration.parserUnavailable'],
  ];

  it.each([
    ['getValidationStatus', validationStatus(), SERVICE_CONTRACT.getValidationStatus],
    ['getJwksStatus', jwksStatus(), SERVICE_CONTRACT.getJwksStatus],
    ['getJwksStatus.issuer', jwksStatus().issuers[0], SERVICE_CONTRACT['getJwksStatus.issuer']],
    ['getConfiguration', configuration(), SERVICE_CONTRACT.getConfiguration],
    ['getConfiguration.parser', configuration().parser, parserKeys],
    [
      'getConfiguration.parserUnavailable',
      configurationWithoutParser('unavailable').parser,
      SERVICE_CONTRACT['getConfiguration.parserUnavailable'],
    ],
    [
      'getConfiguration.httpJwksLoader',
      configuration().httpJwksLoader,
      SERVICE_CONTRACT['getConfiguration.httpJwksLoader'],
    ],
    [
      'getConfiguration.issuer',
      configuration().issuers[ISSUER],
      SERVICE_CONTRACT['getConfiguration.issuer'],
    ],
    ['getHealthInfo', healthInfo(), SERVICE_CONTRACT.getHealthInfo],
  ])('hold exactly the keys the service sends for %s', (_entry, payload, keys) => {
    expect(Object.keys(payload).sort((a, b) => a.localeCompare(b))).toEqual(
      [...keys].sort((a, b) => a.localeCompare(b))
    );
  });
});

describe('a payload a test loads', () => {
  it('is refused when an override names a key the service does not send', () => {
    expect(() => loaded({ config: configuration({ algorithmPreference: ['RS256'] }) })).toThrow(
      "The payload names 'algorithmPreference', which the service does not send"
    );
  });
});

describe('QwcJwtStatusConfig', () => {
  beforeEach(() => {
    jest.useFakeTimers();
  });

  afterEach(() => {
    jest.useRealTimers();
  });

  describe('loading', () => {
    it('starts in the loading state and shows it', () => {
      const component = new QwcJwtStatusConfig();

      expect(component._loading).toBe(true);
      expect(textOf(component.render(), 'status-config-loading')).toBe(
        'Loading status and configuration...'
      );
    });

    it('stores the result of each of the four service methods', async () => {
      const component = new QwcJwtStatusConfig();
      component.jsonRpc.getValidationStatus.mockResolvedValue({ result: validationStatus() });
      component.jsonRpc.getJwksStatus.mockResolvedValue({ result: jwksStatus() });
      component.jsonRpc.getConfiguration.mockResolvedValue({ result: configuration() });
      component.jsonRpc.getHealthInfo.mockResolvedValue({ result: healthInfo() });

      await component._loadAllData();

      expect(component._validationStatus).toEqual(validationStatus());
      expect(component._jwksStatus).toEqual(jwksStatus());
      expect(component._configuration).toEqual(configuration());
      expect(component._healthInfo).toEqual(healthInfo());
      expect(component._loading).toBe(false);
      expect(component._error).toBeNull();
    });

    it('shows the error of a failed call with a retry button', async () => {
      const component = new QwcJwtStatusConfig();
      component.jsonRpc.getJwksStatus.mockRejectedValue(new Error('connection lost'));

      await component._loadAllData();
      const markup = component.render();

      expect(component._error).toBe('Failed to load data: connection lost');
      expect(textOf(markup, 'status-config-error')).toBe('Failed to load data: connection lost');
      expect(markup).toContain('Retry');
      expect(component._loading).toBe(false);
    });

    it('loads again on refresh', () => {
      const component = new QwcJwtStatusConfig();

      component._refresh();

      expect(component.jsonRpc.getValidationStatus).toHaveBeenCalledTimes(1);
      expect(component.jsonRpc.getHealthInfo).toHaveBeenCalledTimes(1);
    });

    it('loads on connection, again every 30 seconds, and stops when disconnected', () => {
      const component = new QwcJwtStatusConfig();

      component.connectedCallback();
      expect(component.jsonRpc.getValidationStatus).toHaveBeenCalledTimes(1);

      jest.advanceTimersByTime(30_000);
      expect(component.jsonRpc.getValidationStatus).toHaveBeenCalledTimes(2);

      component.disconnectedCallback();
      jest.advanceTimersByTime(60_000);
      expect(component.jsonRpc.getValidationStatus).toHaveBeenCalledTimes(2);
    });

    it('disconnects without a running interval', () => {
      expect(() => new QwcJwtStatusConfig().disconnectedCallback()).not.toThrow();
    });

    it('shows that no data is available when a payload is missing', () => {
      const component = loaded();
      component._configuration = null;

      expect(component.render()).toContain('No data available');
    });
  });

  describe('health', () => {
    it('shows Healthy for the answer UP', () => {
      const markup = loaded().render();

      expect(markup).toContain('health-indicator health-healthy');
      expect(markup).toContain('health-dot healthy');
      expect(markup).toContain('Healthy');
      expect(markup).not.toContain('Issues Detected');
      expect(markup).not.toContain('status-config-issues-section');
    });

    it('shows Issues Detected and every issue for the answer DOWN', () => {
      const issue = `Issuer ${ISSUER}: key loader status is error`;
      const markup = loaded({
        health: healthInfo({ healthStatus: 'DOWN', issues: [issue] }),
      }).render();

      expect(markup).toContain('health-indicator health-issues');
      expect(markup).toContain('health-dot issues');
      expect(markup).toContain('Issues Detected');
      expect(markup).not.toContain('Healthy');
      expect(markup).toContain('status-config-issues-section');
      expect(markup).toContain(issue);
    });

    it('shows no indicator without a health answer', () => {
      const component = loaded();
      component._healthInfo = null;

      expect(component.render()).not.toContain('status-config-health-indicator');
    });
  });

  describe('status overview', () => {
    it('shows an active validator', () => {
      const markup = loaded()._renderStatusOverview();

      expect(markup).toContain('status-indicator status-active');
      expect(markup).toContain('JWT validation is active and ready');
      expect(markup).toMatch(/Validation Enabled<\/div>\s*<div class="metric-value">Yes</);
      expect(markup).toMatch(/Validator Available<\/div>\s*<div class="metric-value">Yes</);
      expect(markup).toMatch(/Overall Status<\/div>\s*<div class="metric-value">ACTIVE</);
    });

    it('shows a missing validator', () => {
      const markup = loaded({
        validation: validationStatus({
          validatorPresent: false,
          status: 'NOT_CONFIGURED',
          statusMessage: 'No TokenValidator is configured',
        }),
      })._renderStatusOverview();

      expect(markup).toContain('status-indicator status-inactive');
      expect(markup).toContain('No TokenValidator is configured');
      expect(markup).toMatch(/Validator Available<\/div>\s*<div class="metric-value">No</);
      expect(markup).toMatch(/Overall Status<\/div>\s*<div class="metric-value">NOT_CONFIGURED</);
    });

    it('falls back to a text of its own without a status message', () => {
      const markup = loaded({
        validation: validationStatus({ statusMessage: '' }),
      })._renderStatusOverview();

      expect(markup).toContain('No status message available');
    });
  });

  describe('issuers', () => {
    it('shows what the service sends for an issuer', () => {
      const markup = loaded()._renderIssuers();

      expect(markup).toContain(`<div class="issuer-name">${ISSUER}</div>`);
      expect(markup).toContain('status-indicator status-ok');
      expect(markup).toMatch(
        /Audience<\/div>\s*<div class="detail-value ">\s*https:\/\/api\.example\.com/
      );
      expect(markup).toMatch(/ID Token Audience<\/div>\s*<div class="detail-value ">\s*client-id/);
    });

    it('marks a missing key source', () => {
      const markup = loaded({
        jwks: jwksStatus({
          issuers: [
            {
              name: ISSUER,
              issuerUri: ISSUER,
              jwksUri: 'not configured',
              loaderStatus: 'undefined',
            },
          ],
        }),
      })._renderIssuers();

      expect(markup).toMatch(/JWKS URI<\/div>\s*<div class="detail-value not-configured">/);
      expect(markup).toContain('status-indicator status-undefined');
    });

    it('says that an external validator exposes no issuer', () => {
      const markup = loaded({
        jwks: jwksStatus({ status: 'EXTERNAL_VALIDATOR', issuers: [] }),
      })._renderIssuers();

      expect(markup).toContain(
        'No issuer configuration is exposed — an external validator is active and handling JWT validation.'
      );
    });

    it('says that no issuer is configured', () => {
      const markup = loaded({
        jwks: jwksStatus({ status: 'NOT_CONFIGURED', issuers: [] }),
      })._renderIssuers();

      expect(markup).toContain('No issuers configured. JWT validation will not be available.');
    });
  });

  describe('parser and HTTP sections', () => {
    it('show the configured limits', () => {
      const component = loaded();

      expect(component._renderParserConfiguration()).toMatch(
        /Max Token Size<\/div>\s*<div class="config-value">8192 bytes</
      );
      expect(component._renderParserConfiguration()).toMatch(
        /Clock Skew<\/div>\s*<div class="config-value">60 seconds</
      );
      expect(textOf(component._renderHttpConfiguration(), 'status-config-http-size-limit')).toBe(
        '8192 bytes'
      );
      expect(component._parserUnavailableNotice()).toBeNull();
    });

    it.each([
      ['unavailable (external validator)', 'Not available — an external validator is in use'],
      ['unavailable (not configured)', 'Not configured'],
    ])('replace the limits by a notice for the marker %s', (marker, notice) => {
      const component = loaded({
        jwks: jwksStatus({ status: 'NOT_CONFIGURED', issuers: [] }),
        config: configurationWithoutParser(marker),
      });

      expect(
        textOf(component._renderParserConfiguration(), 'status-config-parser-unavailable')
      ).toBe(notice);
      expect(textOf(component._renderHttpConfiguration(), 'status-config-http-size-limit')).toBe(
        notice
      );
      expect(component.render()).not.toContain('bytes');
    });
  });

  describe('the whole page', () => {
    it('reads no key the service does not send and renders every section', () => {
      const markup = loaded().render();

      expect(markup).toContain('data-testid="status-config-container"');
      expect(markup).toContain('data-testid="status-overview-section"');
      expect(markup).toContain('data-testid="status-config-issuers-section"');
      expect(markup).toContain('data-testid="status-config-parser-section"');
      expect(markup).toContain('data-testid="status-config-http-section"');
      expect(markup).toContain('data-testid="status-config-refresh-button"');
      expect(markup).not.toContain('undefined');
    });

    it('fails this test when the page reads a key the service does not send', () => {
      const component = loaded({ validation: { enabled: true } });

      expect(() => component.render()).toThrow(
        "The page reads 'status', which the service does not send"
      );
    });
  });

  describe('_formatValue', () => {
    it.each([
      [null, { text: 'not set', className: 'null' }],
      [undefined, { text: 'not set', className: 'null' }],
      [true, { text: 'true', className: 'boolean true' }],
      [false, { text: 'false', className: 'boolean false' }],
      ['', { text: 'empty', className: 'null' }],
      ['value', { text: 'value', className: '' }],
      [42, { text: '42', className: '' }],
    ])('formats %p', (value, expected) => {
      expect(new QwcJwtStatusConfig()._formatValue(value)).toEqual(expected);
    });
  });
});
