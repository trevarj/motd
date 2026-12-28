(() => {
  const still = document.querySelector('#conversation');
  const video = document.querySelector('.phone video');
  const play = document.querySelector('.play');
  const dots = document.querySelector('.dots');
  const buttons = [...dots.querySelectorAll('button')];
  const demos = document.querySelectorAll('.demos a');
  let current = 0;

  function select(index) {
    if (index === current) return;
    buttons[current].setAttribute('aria-pressed', 'false');
    buttons[current].tabIndex = -1;
    if (current) demos[current - 1].removeAttribute('aria-current');
    if (video.childElementCount) {
      video.pause();
      video.replaceChildren();
      video.load(); // Abort the previous request and discard its buffered data.
    }
    current = index;
    buttons[index].setAttribute('aria-pressed', 'true');
    buttons[index].tabIndex = 0;
    still.hidden = index !== 0;
    video.hidden = play.hidden = index === 0;
    video.controls = false;
    if (!index) {
      video.removeAttribute('poster');
      return;
    }
    const demo = demos[index - 1];
    const name = buttons[index].getAttribute('aria-label');
    demo.setAttribute('aria-current', 'true');
    video.poster = demo.href.replace(/\.mp4$/, '.webp');
    video.setAttribute('aria-label', name);
    video.setAttribute('aria-describedby', demo.querySelector('small').id);
    play.setAttribute('aria-label', `Play: ${name}`);
    play.title = `Play: ${name}`;
  }

  async function start() {
    const demo = demos[current - 1];
    if (!video.childElementCount) {
      for (const format of ['webm', 'mp4']) {
        const source = document.createElement('source');
        source.type = `video/${format}`;
        source.src = demo.href.replace(/\.mp4$/, `.${format}`);
        video.append(source);
      }
      const captions = document.createElement('track');
      captions.kind = 'captions';
      captions.label = 'English';
      captions.srclang = 'en';
      captions.src = demo.href.replace(/\.mp4$/, '.vtt');
      video.append(captions);
    }
    play.hidden = true;
    video.controls = true;
    video.focus({ preventScroll: true });
    video.scrollIntoView({ block: 'nearest' });
    try {
      await video.play();
    } catch (error) {
      // Selecting another slide interrupts play(). Keep native controls for a blocked play.
      if (error.name !== 'AbortError' && error.name !== 'NotAllowedError') throw error;
    }
  }

  buttons.forEach((button, index) => {
    button.title = button.getAttribute('aria-label');
    button.addEventListener('click', () => select(index));
    button.addEventListener('keydown', event => {
      let next;
      switch (event.key) {
        case 'ArrowLeft': next = (index + buttons.length - 1) % buttons.length; break;
        case 'ArrowRight': next = (index + 1) % buttons.length; break;
        case 'Home': next = 0; break;
        case 'End': next = buttons.length - 1; break;
        default: return;
      }
      event.preventDefault();
      select(next);
      buttons[next].focus();
    });
  });
  dots.hidden = false;
  play.addEventListener('click', start);
  demos.forEach((demo, index) => {
    demo.setAttribute('aria-label', `Play: ${buttons[index + 1].title}`);
    demo.setAttribute('aria-describedby', demo.querySelector('small').id);
    demo.setAttribute('aria-controls', 'phone');
    demo.addEventListener('click', event => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey || event.button !== 0) return;
      event.preventDefault();
      select(index + 1);
      start();
    });
  });
})();
