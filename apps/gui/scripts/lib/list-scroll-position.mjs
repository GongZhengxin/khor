// Self-contained DOM predicates are also serialized into the browser by Playwright.
export function listAtHome() {
  const port = document.querySelector('[data-pane-body]');
  const group = port?.querySelector('[data-side-group="pin"]');
  if (!port || !group || document.activeElement !== group || port.scrollTop !== 0) return false;
  const view = port.getBoundingClientRect();
  const bounds = group.getBoundingClientRect();
  return bounds.bottom > view.top && bounds.top < view.bottom;
}

export function listReadingAt({top, after}) {
  const port = document.querySelector('[data-pane-body]');
  if (!port || Math.abs(port.scrollTop - top) >= 2) return false;
  const view = port.getBoundingClientRect();
  const row = [...port.querySelectorAll('[data-side-row]')].find(row => {
    const bounds = row.getBoundingClientRect();
    return bounds.bottom > view.top && bounds.top < view.bottom;
  });
  if (!row || !(Number(row.dataset.sideRow.split('-').at(-1)) > after)) return false;
  return {id: row.dataset.sideRow, offset: row.getBoundingClientRect().top - view.top};
}
