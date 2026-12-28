(() => {
  // Resolve the palette before loading the stylesheet or any theme-specific art.
  const key = 'motd:theme';
  const system = matchMedia('(prefers-color-scheme: dark)');
  const picker = document.createElement('select');
  picker.setAttribute('aria-label', 'Site theme');
  for (const name of ['System', 'Light', 'Dark']) picker.add(new Option(name, name.toLowerCase()));

  function applyTheme() {
    const theme = picker.value === 'system' ? (system.matches ? 'dark' : 'light') : picker.value;
    document.documentElement.dataset.theme = theme;
    picker.title = `Site theme: ${picker.selectedOptions[0].text}`;
  }

  function restoreTheme() {
    let saved;
    try {
      saved = localStorage.getItem(key);
    } catch (error) {
      if (error.name !== 'SecurityError') throw error;
      return applyTheme();
    }
    picker.value = saved === 'light' || saved === 'dark' ? saved : 'system';
    applyTheme();
  }

  restoreTheme();
  system.addEventListener('change', applyTheme);
  window.addEventListener('storage', event => {
    if (event.key === key || event.key === null) restoreTheme();
  });
  window.addEventListener('pageshow', event => {
    if (event.persisted) restoreTheme();
  });
  picker.addEventListener('change', () => {
    applyTheme();
    try {
      if (picker.value === 'system') localStorage.removeItem(key);
      else localStorage.setItem(key, picker.value);
    } catch (error) {
      // A blocked or full storage area needn't prevent switching on this page.
      if (error.name !== 'SecurityError' && error.name !== 'QuotaExceededError') throw error;
    }
  });

  document.addEventListener('DOMContentLoaded', () => {
    const links = document.querySelector('.header-links');
    const theme = document.createElement('span');
    theme.className = 'theme';
    theme.append(picker);
    links.after(theme);

    const toggle = document.createElement('button');
    toggle.className = 'menu-toggle';
    toggle.type = 'button';
    toggle.setAttribute('aria-label', 'Project menu');
    links.id = 'project-links';
    toggle.setAttribute('aria-controls', links.id);
    toggle.setAttribute('aria-expanded', 'false');
    links.before(toggle);

    const isOpen = () => toggle.getAttribute('aria-expanded') === 'true';
    const close = () => toggle.setAttribute('aria-expanded', 'false');
    toggle.addEventListener('click', () => toggle.setAttribute('aria-expanded', String(!isOpen())));
    links.addEventListener('click', close);
    document.addEventListener('keydown', event => {
      if (event.key === 'Escape' && isOpen()) {
        close();
        toggle.focus();
      }
    });
    for (const type of ['focusin', 'pointerdown']) {
      document.addEventListener(type, event => {
        if (isOpen() && !links.contains(event.target) && event.target !== toggle) close();
      });
    }
  });
})();
