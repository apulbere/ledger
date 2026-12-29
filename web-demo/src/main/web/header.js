// The header of both pages.
import { idle, reset } from './runtime.js';

const header = document.querySelector('header');
header.innerHTML = `
  <h1>Ledger</h1>
  <nav>
    <a href="./">Demo UI</a>
    <a href="swagger.html">Swagger UI</a>
    <a href="https://github.com/apulbere/ledger">github.com/apulbere/ledger</a>
    <button type="button" id="reset">Reset demo</button>
  </nav>
  <p>A double-entry ledger in Java (GraalVM Web Image) and PostgreSQL, both running as WebAssembly.
    Kafka and CDC are simulated. <span id="storage"></span></p>`;

for (const link of header.querySelectorAll('a')) {
  if (link.href === location.href) link.setAttribute('aria-current', 'page');
  // The other page opens the same saved database, so finish saving before leaving.
  link.addEventListener('click', async (event) => {
    if (event.metaKey || event.ctrlKey || event.shiftKey) return;
    event.preventDefault();
    await idle();
    location.href = link.href;
  });
}
document.getElementById('reset').addEventListener('click', reset);
