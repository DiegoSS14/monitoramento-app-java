(() => {
  "use strict";

  const results = document.querySelector("[data-incident-results]");
  if (results) initializePolling(results);

  const contextPanel = document.querySelector("[data-context-copy]");
  if (contextPanel) {
    initializeContextCopy(contextPanel);
    initializeContextModal(contextPanel);
  }

  const applicationChoice = document.querySelector("[data-application-choice]");
  if (applicationChoice) applicationChoice.addEventListener("change", () => {
    const url = new URL("/incidents", window.location.origin);
    if (applicationChoice.value) url.searchParams.set("applicationId", applicationChoice.value);
    window.location.assign(url);
  });
  const inspection = document.getElementById("incident-inspection");
  if (inspection && window.location.hash === "#incident-inspection") inspection.focus({ preventScroll: true });

  function initializePolling(initialResults) {
    const toggle = document.getElementById("incident-poll-toggle");
    const status = document.getElementById("incident-poll-status");
    if (!toggle || !status) return;

    const intervalMs = 3000;
    const maxRetries = 5;
    let timer = null;
    let inFlight = false;
    let paused = false;
    let retries = 0;

    function setPaused(value, message) {
      paused = value;
      toggle.setAttribute("aria-pressed", String(paused));
      toggle.textContent = paused ? "Retomar atualização" : "Pausar atualização";
      status.textContent = message || (paused ? "Atualização automática pausada." : "Atualização automática a cada 3 segundos.");
      if (!paused) schedule(intervalMs);
      else clearTimeout(timer);
    }

    function hasTextSelectionInside(root) {
      const selection = window.getSelection();
      return Boolean(selection && !selection.isCollapsed && selection.anchorNode &&
        (root.contains(selection.anchorNode) || root.contains(selection.focusNode)));
    }

    function hasFocusedControlInside(root) {
      const active = document.activeElement;
      return Boolean(active && root.contains(active) && active.matches(
        "a, button, input, select, textarea, summary, [tabindex]:not([tabindex='-1'])"
      ));
    }

    async function refresh() {
      if (paused || inFlight || document.hidden) return;
      if (document.querySelector("[data-context-modal][open]")) {
        schedule(intervalMs);
        return;
      }
      const current = document.querySelector("[data-incident-results]");
      if (!current) return;
      if (hasTextSelectionInside(current) || hasFocusedControlInside(current)) {
        setPaused(true, "Atualização pausada para preservar foco ou seleção nos resultados.");
        return;
      }

      inFlight = true;
      const currentUrl = new URL(window.location.href);
      currentUrl.pathname = "/incidents/fragment";
      currentUrl.hash = "";
      try {
        const response = await fetch(currentUrl, { headers: { Accept: "text/html" }, credentials: "same-origin" });
        if (!response.ok) throw new Error("Falha ao atualizar resultados.");
        const html = await response.text();
        if (paused || document.hidden || document.querySelector("[data-context-modal][open]")) return;
        const parsed = new DOMParser().parseFromString(html, "text/html");
        const next = parsed.getElementById("incident-results");
        const live = document.querySelector("[data-incident-results]");
        if (!next || !live) throw new Error("Resposta de atualização inválida.");
        if (hasTextSelectionInside(live) || hasFocusedControlInside(live)) {
          setPaused(true, "Atualização pausada para preservar foco ou seleção nos resultados.");
          return;
        }
        const scrollX = window.scrollX;
        const scrollY = window.scrollY;
        live.replaceWith(document.importNode(next, true));
        window.scrollTo(scrollX, scrollY);
        retries = 0;
        // Keep the live status quiet; replacing results must not announce the whole list.
      } catch (failure) {
        retries += 1;
        if (retries >= maxRetries) {
          setPaused(true, "Não foi possível atualizar após várias tentativas. Retome para tentar novamente.");
        } else {
          status.textContent = `Falha ao atualizar. Nova tentativa ${retries} de ${maxRetries} em instantes.`;
        }
      } finally {
        inFlight = false;
        if (!paused) schedule(retries > 0 ? Math.min(intervalMs * (2 ** retries), 30000) : intervalMs);
      }
    }

    function schedule(delay) {
      clearTimeout(timer);
      if (!paused && !document.hidden) timer = window.setTimeout(refresh, delay);
    }

    toggle.addEventListener("click", () => {
      setPaused(!paused, paused ? "Atualização automática retomada." : "Atualização automática pausada.");
    });
    document.addEventListener("focusin", (event) => {
      const current = document.querySelector("[data-incident-results]");
      if (!current || !current.contains(event.target)) return;
      setPaused(true, "Atualização pausada para preservar o foco nos resultados.");
    });
    document.addEventListener("selectionchange", () => {
      const current = document.querySelector("[data-incident-results]");
      if (current && hasTextSelectionInside(current)) {
        setPaused(true, "Atualização pausada para preservar a seleção nos resultados.");
      }
    });
    document.addEventListener("visibilitychange", () => {
      if (document.hidden) clearTimeout(timer);
      else if (!paused) schedule(intervalMs);
    });
    schedule(intervalMs);
  }

  function initializeContextCopy(panel) {
    const copyButton = panel.querySelector("[data-copy-context]");
    const status = panel.querySelector("[data-context-status]");
    const fallback = panel.querySelector("[data-context-fallback]");
    const textarea = panel.querySelector("[data-context-textarea]");
    const selectButton = panel.querySelector("[data-select-context]");
    if (!copyButton || !status || !fallback || !textarea || !selectButton) return;

    let markdown = "";
    copyButton.addEventListener("click", async () => {
      copyButton.disabled = true;
      status.textContent = "Gerando contexto Markdown…";
      fallback.hidden = true;
      try {
        markdown = await loadContext(copyButton.dataset.contextUrl);
        if (navigator.clipboard && typeof navigator.clipboard.writeText === "function") {
          try {
            await navigator.clipboard.writeText(markdown);
            status.textContent = "Contexto copiado para a área de transferência.";
            return;
          } catch (clipboardFailure) {
            // Permite o fallback manual abaixo quando a permissão do clipboard é negada.
          }
        }
        textarea.value = markdown;
        fallback.hidden = false;
        status.textContent = "A cópia automática não está disponível. Selecione o texto para copiar manualmente.";
      } catch (failure) {
        status.textContent = "Não foi possível gerar o contexto. Verifique a conexão e tente novamente.";
      } finally {
        copyButton.disabled = false;
      }
    });
    selectButton.addEventListener("click", () => {
      textarea.focus();
      textarea.select();
      status.textContent = "Texto selecionado. Use Ctrl+C (ou ⌘C) para copiar manualmente.";
    });
  }

  async function loadContext(href, signal) {
    const url = new URL(href, window.location.href);
    if (url.origin !== window.location.origin) throw new Error("Origem inválida.");
    const response = await fetch(url, {
      credentials: "same-origin", mode: "same-origin", redirect: "error", cache: "no-store",
      headers: { Accept: "text/plain" }, signal
    });
    if (!response.ok || !/^text\/plain(?:;|$)/i.test(response.headers.get("Content-Type") || "")) {
      throw new Error("Resposta de contexto inválida.");
    }
    return response.text();
  }

  function initializeContextModal(panel) {
    const trigger = panel.querySelector("[data-view-context]");
    const modal = panel.querySelector("[data-context-modal]");
    if (!trigger || !modal || typeof modal.showModal !== "function") return;
    const close = modal.querySelector("[data-close-context]");
    const status = modal.querySelector("[data-modal-status]");
    const content = modal.querySelector("[data-modal-content]");
    const textarea = modal.querySelector("[data-modal-textarea]");
    const copy = modal.querySelector("[data-modal-copy]");
    let request = null;
    let previousOverflow = "";

    trigger.addEventListener("click", async (event) => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      if (modal.open) return;
      const current = new AbortController();
      request = current;
      textarea.value = "";
      content.hidden = true;
      copy.disabled = true;
      status.textContent = "Carregando contexto Markdown…";
      content.setAttribute("aria-busy", "true");
      previousOverflow = document.body.style.overflow;
      document.body.style.overflow = "hidden";
      modal.showModal();
      try {
        const markdown = await loadContext(trigger.href, current.signal);
        if (request !== current || !modal.open) return;
        textarea.value = markdown;
        content.hidden = false;
        copy.disabled = false;
        status.textContent = "Contexto carregado. Revise antes de copiar.";
      } catch (failure) {
        if (request === current && modal.open) {
          status.textContent = "Não foi possível carregar o contexto. Feche e tente novamente.";
        }
      } finally {
        if (request === current) content.setAttribute("aria-busy", "false");
      }
    });
    close.addEventListener("click", () => modal.close());
    let pointerStartedOutside = false;
    function isOutsideModal(event) {
      const bounds = modal.getBoundingClientRect();
      return event.target === modal && (event.clientX < bounds.left || event.clientX > bounds.right ||
        event.clientY < bounds.top || event.clientY > bounds.bottom);
    }
    modal.addEventListener("pointerdown", (event) => {
      pointerStartedOutside = isOutsideModal(event);
    });
    modal.addEventListener("click", (event) => {
      if (pointerStartedOutside && isOutsideModal(event)) modal.close();
      pointerStartedOutside = false;
    });
    modal.addEventListener("keydown", (event) => {
      if (event.key !== "Tab") return;
      const controls = Array.from(modal.querySelectorAll("button:not(:disabled), textarea"))
        .filter(control => control.getClientRects().length > 0);
      const first = controls[0];
      const last = controls[controls.length - 1];
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    });
    modal.addEventListener("close", () => {
      if (request) request.abort();
      request = null;
      textarea.value = "";
      content.hidden = true;
      document.body.style.overflow = previousOverflow;
      trigger.focus({ preventScroll: true });
    });
    copy.addEventListener("click", async () => {
      const current = request;
      copy.disabled = true;
      try {
        await navigator.clipboard.writeText(textarea.value);
        if (request === current && modal.open) status.textContent = "Contexto copiado para a área de transferência.";
      } catch (failure) {
        if (request === current && modal.open) {
          textarea.focus();
          textarea.select();
          status.textContent = "A cópia automática não está disponível. Use Ctrl+C (ou ⌘C) para copiar o texto selecionado.";
        }
      } finally {
        if (request === current && modal.open) copy.disabled = false;
      }
    });
  }
})();
