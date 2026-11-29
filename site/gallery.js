const menu = document.querySelector('.shot-menu');
let screen = document.querySelector('#screen');
const fullSize = document.querySelector('.screen-link');
const caption = document.querySelector('#caption');
const previewStatus = document.querySelector('#preview-status');
let selection = 0;

for (const link of menu.querySelectorAll('a')) {
  const description = link.dataset.alt;
  link.setAttribute('aria-label', description);
  link.addEventListener('click', async event => {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey || event.button !== 0) return;
    event.preventDefault();
    const request = ++selection;
    previewStatus.textContent = '';
    if (link.hasAttribute('aria-current')) return;
    const preview = new Image(1080, 2400);
    preview.id = screen.id;
    preview.alt = description;
    preview.src = link.href;
    try {
      await preview.decode();
    } catch {
      if (request === selection) previewStatus.textContent = 'Could not load screenshot.';
      return;
    }
    if (request !== selection) return;
    menu.querySelector('[aria-current]').removeAttribute('aria-current');
    link.setAttribute('aria-current', 'true');
    screen.replaceWith(preview);
    screen = preview;
    fullSize.href = link.href;
    fullSize.setAttribute('aria-label', `Open full-size screenshot: ${description}`);
    caption.textContent = description;
  });
}

const stage = document.querySelector('.exposure');
const motion = matchMedia('(hover: hover) and (pointer: fine) and (prefers-reduced-motion: no-preference) and (min-width: 48.01rem)');
stage.addEventListener('pointermove', event => {
  if (!motion.matches) return;
  const x = event.offsetX / stage.clientWidth - 0.5;
  const y = event.offsetY / stage.clientHeight - 0.5;
  stage.style.setProperty('--tilt', `rotateY(${x * 10}deg) rotateX(${-y * 7}deg)`);
});
stage.addEventListener('pointerleave', () => stage.style.removeProperty('--tilt'));
