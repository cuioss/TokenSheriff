/**
 * Tests of the token debugger the Dev UI serves. The results below hold the keys
 * TokenSheriffDevUIRuntimeService.validateToken sends.
 */

import { QwcJwtDebugger } from '../../../main/resources/dev-ui/qwc-jwt-debugger.js';

const TOKEN = 'header.payload.signature';

/** What validateToken sends for an accepted token. */
const acceptedResult = () => ({
  valid: true,
  tokenType: 'ACCESS_TOKEN',
  claims: { iss: 'https://issuer.example.com', sub: 'user-1' },
  issuer: 'https://issuer.example.com',
});

/** What validateToken sends for a refused token. */
const refusedResult = () => ({
  valid: false,
  error: 'Signature validation failed',
  details: 'Access token validation failed',
});

/**
 * Creates the debugger with a token input the test can read.
 *
 * @returns {{component: QwcJwtDebugger, input: {value: string}}} the component and its input field
 */
const createDebugger = () => {
  const component = new QwcJwtDebugger();
  const input = { value: 'stale' };
  component.shadowRoot.querySelector = jest.fn(selector =>
    selector === '.token-input' ? input : null
  );
  return { component, input };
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

describe('QwcJwtDebugger', () => {
  it('is registered as the element the Dev UI page names', () => {
    expect(customElements.get('qwc-jwt-debugger')).toBe(QwcJwtDebugger);
  });

  it('starts without a token and without a result', () => {
    const { component } = createDebugger();
    const markup = component.render();

    expect(component._token).toBe('');
    expect(component._validationResult).toBeNull();
    expect(component._validating).toBe(false);
    expect(markup).toContain('data-testid="jwt-debugger-token-input"');
    expect(textOf(markup, 'jwt-debugger-validate-button')).toBe('Validate Token');
    expect(markup).not.toContain('data-testid="jwt-debugger-result"');
  });

  describe('token input', () => {
    it('takes the token from the input event', () => {
      const { component } = createDebugger();

      component._handleTokenInput({ target: { value: TOKEN } });

      expect(component._token).toBe(TOKEN);
    });

    it('clears token, result and input field', () => {
      const { component, input } = createDebugger();
      component._token = TOKEN;
      component._validationResult = acceptedResult();

      component._clearToken();

      expect(component._token).toBe('');
      expect(component._validationResult).toBeNull();
      expect(input.value).toBe('');
    });

    it('loads a sample token of three parts into state and input field', () => {
      const { component, input } = createDebugger();

      component._loadSampleToken();

      expect(component._token.split('.')).toHaveLength(3);
      expect(input.value).toBe(component._token);
    });
  });

  describe('validation', () => {
    it.each(['', '   \t\n'])('asks for a token and calls no service for %p', async token => {
      const { component } = createDebugger();
      component._token = token;

      await component._validateToken();

      expect(component._validationResult).toEqual({
        valid: false,
        error: 'Please enter a JWT token',
      });
      expect(component.jsonRpc.validateToken).not.toHaveBeenCalled();
    });

    it('sends the trimmed token and keeps the verdict of the service', async () => {
      const { component } = createDebugger();
      component._token = `  ${TOKEN}\n`;
      component.jsonRpc.validateToken.mockResolvedValue({ result: acceptedResult() });

      await component._validateToken();

      expect(component.jsonRpc.validateToken).toHaveBeenCalledTimes(1);
      expect(component.jsonRpc.validateToken).toHaveBeenCalledWith({ token: TOKEN });
      expect(component._validationResult).toEqual(acceptedResult());
      expect(component._validating).toBe(false);
    });

    it('shows that it validates until the service answers', async () => {
      const { component } = createDebugger();
      component._token = TOKEN;
      component._validationResult = refusedResult();
      let answer;
      component.jsonRpc.validateToken.mockReturnValue(
        new Promise(resolve => {
          answer = resolve;
        })
      );

      const validation = component._validateToken();

      expect(component._validating).toBe(true);
      expect(component._validationResult).toBeNull();
      expect(component.render()).toContain('Validating...');

      answer({ result: acceptedResult() });
      await validation;

      expect(component._validating).toBe(false);
      expect(textOf(component.render(), 'jwt-debugger-validate-button')).toBe('Validate Token');
    });

    it('reports a failed call as an invalid result', async () => {
      const { component } = createDebugger();
      component._token = TOKEN;
      const failure = new Error('connection lost');
      component.jsonRpc.validateToken.mockRejectedValue(failure);

      await component._validateToken();

      expect(component._validationResult).toEqual({
        valid: false,
        error: 'Failed to validate token: connection lost',
      });
      expect(component._validating).toBe(false);
      // eslint-disable-next-line no-console
      expect(console.error).toHaveBeenCalledWith('Error validating token:', failure);
    });
  });

  describe('result', () => {
    it('shows an accepted token with its type and claims', () => {
      const { component } = createDebugger();
      component._validationResult = acceptedResult();

      const markup = component.render();

      expect(textOf(markup, 'jwt-debugger-result-title')).toBe('Token is Valid');
      expect(markup).toContain('result-card result-success');
      expect(markup).toContain('result-icon icon-success');
      expect(markup).toContain('result-title result-title-success');
      expect(markup).toContain('<div class="info-value">ACCESS_TOKEN</div>');
      expect(markup).toContain('data-testid="jwt-debugger-claims"');
      expect(markup).toContain(JSON.stringify(acceptedResult().claims, null, 2));
      expect(markup).not.toContain('error-message');
    });

    it('shows an accepted token without type and claims', () => {
      const { component } = createDebugger();
      component._validationResult = { valid: true };

      const markup = component.render();

      expect(markup).toContain('<div class="info-value">Unknown</div>');
      expect(markup).not.toContain('data-testid="jwt-debugger-claims"');
    });

    it('shows a refused token with error and details', () => {
      const { component } = createDebugger();
      component._validationResult = refusedResult();

      const markup = component.render();

      expect(textOf(markup, 'jwt-debugger-result-title')).toBe('Token is Invalid');
      expect(markup).toContain('result-card result-error');
      expect(markup).toContain('result-icon icon-error');
      expect(markup).toContain('result-title result-title-error');
      expect(markup).toContain('<div class="error-message">Signature validation failed</div>');
      expect(markup).toContain('Access token validation failed');
      expect(markup).not.toContain('Token Claims');
    });

    it('falls back to a text of its own for a refusal without error', () => {
      const { component } = createDebugger();
      component._validationResult = { valid: false };

      const markup = component.render();

      expect(markup).toContain('<div class="error-message">Token validation failed</div>');
    });
  });
});
