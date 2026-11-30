(() => {
  "use strict";

  document.addEventListener("click", async (event) => {
    const copyButton = event.target.closest("[data-copy-target]");
    if (copyButton) {
      const source = document.getElementById(copyButton.dataset.copyTarget);
      const feedback = document.getElementById(copyButton.dataset.copyFeedback);
      const fallback = document.getElementById(copyButton.dataset.copyFallback);
      if (!source || !feedback || !fallback) return;

      feedback.textContent = "";
      try {
        if (!navigator.clipboard || typeof navigator.clipboard.writeText !== "function") {
          throw new Error("Clipboard indisponível");
        }
        await navigator.clipboard.writeText(source.textContent);
        feedback.textContent = "Copiado para a área de transferência.";
        fallback.hidden = true;
      } catch {
        fallback.hidden = false;
        feedback.textContent = "Não foi possível copiar automaticamente. Selecione o conteúdo abaixo e copie manualmente.";
      }
      return;
    }

    const selectButton = event.target.closest("[data-select-fallback]");
    if (!selectButton) return;
    const field = document.getElementById(selectButton.dataset.selectFallback);
    const feedback = document.getElementById(selectButton.dataset.copyFeedback);
    if (!field) return;
    field.focus();
    field.select();
    if (feedback) feedback.textContent = "Conteúdo selecionado. Use Ctrl+C (ou ⌘C) para copiar.";
  });

  const list = document.querySelector("[data-source-list]");
  if (!list) return;

  const template = document.querySelector("#source-template");
  const addButton = document.querySelector("[data-add-source]");
  const count = document.querySelector("[data-source-count]");
  const maxSources = 10;
  const sourceMinimum = 1;
  const sourceFieldNames = {
    type: "type",
    root: "rootId",
    path: "relativePath",
    position: "initialPosition",
    explicit: "initialPositionExplicit"
  };

  const rows = () => Array.from(list.querySelectorAll("[data-source-row]"));

  function syncHistoricalConfirmation(row) {
    const position = row.querySelector("[data-initial-position]");
    const confirmation = row.querySelector("[data-historical-confirmation]");
    if (position && confirmation) confirmation.hidden = position.value !== "BEGINNING";
  }

  function updateCount() {
    const total = rows().length;
    if (count) count.textContent = `${total} de ${maxSources} fontes`;
    if (addButton) {
      addButton.disabled = total >= maxSources;
      addButton.setAttribute("aria-disabled", String(total >= maxSources));
      addButton.classList.toggle("opacity-50", total >= maxSources);
      addButton.classList.toggle("cursor-not-allowed", total >= maxSources);
    }
    rows().forEach((row) => {
      const remove = row.querySelector("[data-remove-source]");
      if (remove) {
        const shouldHide = total <= sourceMinimum;
        remove.hidden = shouldHide;
        remove.classList.toggle("hidden", shouldHide);
        remove.disabled = total <= sourceMinimum;
        remove.setAttribute("aria-disabled", String(total <= sourceMinimum));
      }
    });
  }

  function reindex() {
    rows().forEach((row, index) => {
      const legend = row.querySelector("legend");
      if (legend) legend.textContent = `Fonte ${index + 1}`;
      const errorIds = [];
      const sourceListError = document.querySelector("#sources-group-error");
      if (sourceListError) errorIds.push(sourceListError.id);
      const groupError = row.querySelector("[data-group-error]");
      if (groupError) {
        groupError.id = `source-${index}-group-error`;
        errorIds.push(groupError.id);
      }
      const describedBy = errorIds.join(" ");
      if (describedBy) {
        row.setAttribute("aria-describedby", describedBy);
        if (legend) legend.setAttribute("aria-describedby", describedBy);
      } else {
        row.removeAttribute("aria-describedby");
        if (legend) legend.removeAttribute("aria-describedby");
      }
      const remove = row.querySelector("[data-remove-source]");
      if (remove) remove.setAttribute("aria-label", `Remover fonte ${index + 1}`);

      row.querySelectorAll("[data-control]").forEach((control) => {
        const field = control.dataset.control;
        const fieldName = sourceFieldNames[field];
        if (!fieldName) return;
        control.name = `sources[${index}].${fieldName}`;
        const id = `source-${index}-${field}`;
        control.id = id;
        if (field === "explicit") control.value = "true";
        if (field === "explicit") {
          const marker = row.querySelector("[data-checkbox-marker], input[type='hidden'][name^='_sources[']");
          if (marker) marker.name = `_sources[${index}].initialPositionExplicit`;
        }
        if (control.type !== "checkbox") {
          const error = row.querySelector(`[data-error-id="${field}"]`);
          control.setAttribute("aria-invalid", String(Boolean(error)));
          const help = row.querySelector(`[data-help-id="${field}"]`);
          const errorId = error ? `source-${index}-${field}-error` : null;
          if (help) {
            help.id = `source-${index}-${field}-help`;
            control.setAttribute("aria-describedby", errorId ? `${help.id} ${errorId}` : help.id);
          }
        }
      });

      row.querySelectorAll("[data-label-for]").forEach((label) => {
        label.htmlFor = `source-${index}-${label.dataset.labelFor}`;
      });
      row.querySelectorAll("[data-help-id]").forEach((help) => {
        help.id = `source-${index}-${help.dataset.helpId}-help`;
      });
      row.querySelectorAll("[data-error-id]").forEach((error) => {
        const field = error.dataset.errorId;
        error.id = `source-${index}-${field}-error`;
      });
      row.querySelectorAll("[data-control]").forEach((control) => {
        if (control.type === "checkbox") {
          const error = row.querySelector(`[data-error-id="${control.dataset.control}"]`);
          if (error) {
            error.id = `source-${index}-${control.dataset.control}-error`;
            control.setAttribute("aria-invalid", "true");
            control.setAttribute("aria-describedby", error.id);
          } else {
            control.setAttribute("aria-invalid", "false");
            control.removeAttribute("aria-describedby");
          }
        }
      });
      syncHistoricalConfirmation(row);
    });
    const form = list.closest("form");
    if (form) {
      form.querySelectorAll("input[type='hidden'][name^='_sources[']").forEach((marker, index) => {
        marker.name = `_sources[${index}].initialPositionExplicit`;
      });
    }
    updateCount();
  }

  list.addEventListener("change", (event) => {
    if (event.target.matches("[data-initial-position]")) {
      syncHistoricalConfirmation(event.target.closest("[data-source-row]"));
    }
  });

  list.addEventListener("click", (event) => {
    const removeButton = event.target.closest("[data-remove-source]");
    if (!removeButton) return;
    const row = removeButton.closest("[data-source-row]");
    if (!row) return;
    const currentRows = rows();
    if (currentRows.length <= sourceMinimum) {
      updateCount();
      return;
    }
    const nextRow = currentRows[currentRows.indexOf(row) + 1] || currentRows[currentRows.indexOf(row) - 1];
    row.remove();
    reindex();
    const nextRemoveButton = nextRow && nextRow.querySelector("[data-remove-source]");
    const focusTarget = nextRemoveButton && !nextRemoveButton.hidden ? nextRemoveButton : addButton;
    if (focusTarget) focusTarget.focus();
  });

  if (addButton && template) {
    addButton.hidden = false;
    addButton.classList.remove("hidden");
    addButton.addEventListener("click", () => {
      const currentRows = rows();
      if (currentRows.length >= maxSources) return;
      const fragment = template.content.cloneNode(true);
      const row = fragment.querySelector("[data-source-row]");
      list.append(fragment);
      reindex();
      const firstControl = row && row.querySelector("[data-control]");
      if (firstControl) firstControl.focus();
    });
    rows().forEach((row) => {
      const remove = row.querySelector("[data-remove-source]");
      if (remove) {
        remove.hidden = false;
        remove.classList.remove("hidden");
        remove.disabled = false;
        remove.removeAttribute("aria-disabled");
      }
    });
  }

  rows().forEach(syncHistoricalConfirmation);
  reindex();
})();
