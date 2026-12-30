/**
 * Jest global setup file
 *
 * This file is executed before all tests run and sets up global mocks
 * and environment configurations for the test suite.
 */

// Mock global console methods to reduce test noise
global.console = {
  ...console,
  warn: jest.fn(),
  error: jest.fn(),
  debug: jest.fn(),
};

// Mock fetch API for HTTP requests
global.fetch = jest.fn(() =>
  Promise.resolve({
    ok: true,
    status: 200,
    json: () => Promise.resolve({}),
    text: () => Promise.resolve(''),
    headers: new Headers(),
  })
);

// Mock customElements registry for web components
const definedElements = new Map();
global.customElements = {
  define: jest.fn((name, constructor) => {
    definedElements.set(name, constructor);
  }),
  get: jest.fn(name => definedElements.get(name)),
  whenDefined: jest.fn(() => Promise.resolve()),
};

// Mock CSS custom properties for styling tests
document.documentElement.style.setProperty('--lumo-base-color', '#ffffff');
document.documentElement.style.setProperty('--lumo-contrast-10pct', 'rgba(0, 0, 0, 0.1)');
document.documentElement.style.setProperty('--lumo-primary-color', '#1976d2');
document.documentElement.style.setProperty('--lumo-success-color', '#4caf50');
document.documentElement.style.setProperty('--lumo-error-color', '#f44336');
document.documentElement.style.setProperty('--lumo-warning-color', '#ff9800');
