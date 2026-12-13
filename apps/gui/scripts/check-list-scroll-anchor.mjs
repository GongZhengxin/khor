import assert from 'node:assert/strict';
import {pathToFileURL} from 'node:url';
import {listAtHome, listReadingAt} from './lib/list-scroll-position.mjs';

export function checkListScrollAnchor() {
  const before = Object.getOwnPropertyDescriptor(globalThis, 'document');
  const row = (id, top, bottom) => ({dataset: {sideRow: `session-${id}`}, getBoundingClientRect: () => ({top, bottom})});
  const visible = row(439, 82, 146);
  const staleEnd = row(984, 35000, 35064);
  const above = row(438, 18, 80);
  const below = row(451, 844, 908);
  let rows = [staleEnd];
  const group = row('pin', 80, 124);
  const port = {scrollTop: 30000, getBoundingClientRect: () => ({top: 80, bottom: 844}),
    querySelector: () => group, querySelectorAll: () => rows};
  const document = {activeElement: group, querySelector: () => port};
  Object.defineProperty(globalThis, 'document', {configurable: true, value: document});
  try {
    // Exact old failure: a retained End range satisfies any id >100 and
    // bottom > viewport.top, although every row is below the actual viewport.
    assert.equal(listReadingAt({top: 30000, after: 100}), false);
    rows = [above, below];
    assert.equal(listReadingAt({top: 30000, after: 100}), false);
    rows = [staleEnd, above, visible, below];
    const oldReady = rows.some(row => Number(row.dataset.sideRow.split('-').at(-1)) > 100);
    const oldAnchor = rows.find(row => row.getBoundingClientRect().bottom > 80);
    assert.equal(oldReady, true);
    assert.equal(oldAnchor.dataset.sideRow, 'session-984', 'the old predicate reproduces the reported wrong-window anchor');
    assert.deepEqual(listReadingAt({top: 30000, after: 100}), {id: 'session-439', offset: 2});
    port.scrollTop = 60000;
    assert.equal(listReadingAt({top: 30000, after: 100}), false, 'correct row geometry with an old scroll origin is not ready');
    port.scrollTop = 30000;
    rows = [row(4, 80, 144)];
    assert.equal(listReadingAt({top: 30000, after: 100}), false, 'the first rows do not prove a middle reading position');
    assert.equal(listAtHome(), false, 'Home focus at an old scroll origin is not enough');
    port.scrollTop = 0;
    assert.equal(listAtHome(), true);
    document.activeElement = null;
    assert.equal(listAtHome(), false, 'Home must still move keyboard focus');
    document.activeElement = group;
    group.getBoundingClientRect = () => ({top: 844, bottom: 888});
    assert.equal(listAtHome(), false, 'Home group must really intersect the viewport');
  } finally {
    if (before) Object.defineProperty(globalThis, 'document', before);
    else delete globalThis.document;
  }
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  checkListScrollAnchor();
  console.log('List scroll anchor: stale ranges, viewport intersection, target origin and Home checks passed');
}
