// Adds a subtle rise-and-fade when an element first scrolls into view.
export const reveal = {
  mounted(el, binding) {
    if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;
    el.classList.add('reveal');
    if (binding.value && typeof binding.value === 'object' && binding.value.delay) {
      el.style.setProperty('--reveal-delay', `${binding.value.delay}ms`);
    }
    if (!('IntersectionObserver' in window)) {
      el.classList.add('is-visible');
      return;
    }
    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            entry.target.classList.add('is-visible');
            observer.unobserve(entry.target);
          }
        }
      },
      { threshold: 0.12, rootMargin: '0px 0px -40px 0px' }
    );
    observer.observe(el);
    el._revealObserver = observer;
  },
  unmounted(el) {
    el._revealObserver?.disconnect();
  },
};
