/**
 * Mock of the Dev UI `jsonrpc` module the real components import.
 *
 * Every method a component calls answers with an empty result, whatever its name, so the mock holds no
 * list of the methods of the service: a component that is constructed in a test can call its backend
 * without a running Dev UI, and a test sets the state it renders by hand. A method is a `jest.fn` that is
 * created at its first use and kept, so a test can assert its calls.
 */

const emptyResult = () => Promise.resolve({ result: null });

export class JsonRpc {
  /**
   * @param {string} extensionName the name the component registers its service under
   */
  constructor(extensionName) {
    this.extensionName = extensionName;
    return new Proxy(this, {
      get(target, name) {
        // `then` stays undefined, or awaiting the object would take it for a promise
        if (typeof name === 'string' && name !== 'then' && !(name in target)) {
          target[name] = jest.fn(emptyResult);
        }
        return target[name];
      },
    });
  }
}
