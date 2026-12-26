import { useEffect, useRef, useState } from "react";

// Dictation only. A transcript must be reviewed and sent from the regular composer.
export function useDictation(open, setInput) {
  const Recognition =
    window.SpeechRecognition || window.webkitSpeechRecognition;
  const active = useRef(null);
  const [listening, listen] = useState(false);
  const [hint, notice] = useState("");
  function stop() {
    const current = active.current;
    active.current = null;
    if (current) current.abort();
    listen(false);
  }
  useEffect(() => {
    if (!open) {
      stop();
      notice("");
    }
    return () => {
      const current = active.current;
      active.current = null;
      current?.abort();
    };
  }, [open]);
  function toggle() {
    if (listening) {
      stop();
      notice("Stopped listening. You can type instead.");
      return;
    }
    try {
      const mic = new Recognition();
      active.current = mic;
      mic.lang = "en-IN";
      mic.interimResults = false;
      mic.continuous = false;
      let replied = false;
      mic.onresult = (e) => {
        if (active.current !== mic) return;
        const words = e.results?.[0]?.[0]?.transcript?.trim();
        if (!words) return;
        replied = true;
        setInput((old) => [old, words].filter(Boolean).join(" ").slice(0, 300));
        notice("Review the transcript, then press Send.");
      };
      mic.onerror = (e) => {
        if (active.current !== mic) return;
        replied = true;
        notice(
          e.error === "not-allowed"
            ? "Microphone permission was denied. Type your message instead."
            : "Voice input is unavailable. Please type your message.",
        );
        listen(false);
      };
      mic.onend = () => {
        if (active.current !== mic) return;
        if (!replied) notice("I didn’t hear anything. Try again or type.");
        active.current = null;
        listen(false);
      };
      mic.start();
      listen(true);
      notice("Listening… Your browser handles voice recognition.");
    } catch {
      stop();
      notice("Voice input is unavailable. Please type instead.");
    }
  }
  return {
    available: Boolean(Recognition && window.isSecureContext),
    hint,
    listening,
    toggle,
    clear: () => {
      stop();
      notice("");
    },
  };
}
