import { boot } from './boot.js';
import { run } from './consumer.js';
import { apiFetch, save } from './runtime.js';

if (await boot()) {
  run(save);
  for (const service of ['journal', 'query']) {
    globalThis.SwaggerUIBundle({
      url: `openapi/${service}.yaml`,
      dom_id: `#${service}`,
      // Its default asks validator.swagger.io.
      validatorUrl: null,
      tryItOutEnabled: true,
      // No list of schemas: it would push the second API far down.
      defaultModelsExpandDepth: -1,
      requestInterceptor: (request) => {
        if (!request.loadSpec) request.userFetch = apiFetch;
        return request;
      },
    });
  }
}
