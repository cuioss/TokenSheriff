/**
 * Mock of the Dev UI `jsonrpc` module the real components import.
 *
 * Every method of the service answers with an empty result, so a component that is constructed in a
 * test can call its backend without a running Dev UI; a test sets the state it renders by hand.
 */

const emptyResult = () => Promise.resolve({ result: null });

export class JsonRpc {
  /**
   * @param {string} extensionName the name the component registers its service under
   */
  constructor(extensionName) {
    this.extensionName = extensionName;
    this.getValidationStatus = jest.fn(emptyResult);
    this.getJwksStatus = jest.fn(emptyResult);
    this.getConfiguration = jest.fn(emptyResult);
    this.getHealthInfo = jest.fn(emptyResult);
  }
}
