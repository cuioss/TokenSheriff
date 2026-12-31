/**
 * Jest DOM setup file
 *
 * This file is executed after Jest environment setup. It provides the DOM matchers of
 * `@testing-library/jest-dom` and cleans up after each test.
 */

import '@testing-library/jest-dom';

// Setup DOM cleanup after each test
afterEach(() => {
  // Reset all mocks
  jest.clearAllMocks();

  // Remove every custom element a test left in the document body
  document.body.querySelectorAll('*').forEach(element => {
    if (element.tagName.includes('-')) {
      element.remove();
    }
  });

  // Reset fetch mock
  global.fetch.mockClear();
});
