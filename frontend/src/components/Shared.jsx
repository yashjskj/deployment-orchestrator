// The primitive components everything else is built from. Inline styles against the CSS custom
// properties in index.html, matching the reference UI's approach — one style system, no build-time
// CSS pipeline to keep in step with it.

import { useEffect } from "react";

export function Btn({ children, onClick, kind = "default", disabled, small, title, style }) {
  const palette = {
    default: { bg: "transparent", border: "var(--rail)", color: "var(--text)" },
    primary: { bg: "var(--accent)", border: "var(--accent)", color: "#06101f" },
    success: { bg: "rgba(34,197,94,0.12)", border: "rgba(34,197,94,0.5)", color: "var(--success)" },
    danger: { bg: "rgba(239,68,68,0.10)", border: "rgba(239,68,68,0.45)", color: "var(--danger)" },
    warning: { bg: "rgba(245,166,35,0.10)", border: "rgba(245,166,35,0.45)", color: "var(--warning)" },
    ghost: { bg: "transparent", border: "transparent", color: "var(--text-muted)" },
  }[kind];

  return (
    <button
      onClick={onClick}
      disabled={disabled}
      title={title}
      style={{
        background: disabled ? "transparent" : palette.bg,
        border: `1px solid ${disabled ? "var(--rail)" : palette.border}`,
        color: disabled ? "var(--text-faint)" : palette.color,
        borderRadius: 6,
        padding: small ? "5px 10px" : "8px 16px",
        fontSize: small ? 11 : 12,
        fontWeight: 600,
        letterSpacing: 0.2,
        cursor: disabled ? "not-allowed" : "pointer",
        whiteSpace: "nowrap",
        ...style,
      }}
    >
      {children}
    </button>
  );
}

export function Field({ label, hint, children, style }) {
  return (
    <label style={{ display: "block", ...style }}>
      <div style={{ fontSize: 9, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)", marginBottom: 6 }}>
        {label?.toUpperCase()}
      </div>
      {children}
      {hint && <div style={{ fontSize: 10, color: "var(--text-faint)", marginTop: 5, lineHeight: 1.5 }}>{hint}</div>}
    </label>
  );
}

const inputStyle = {
  width: "100%",
  background: "var(--panel)",
  border: "1px solid var(--rail)",
  borderRadius: 6,
  color: "var(--text)",
  fontSize: 12,
  padding: "8px 10px",
  outline: "none",
};

export function Input({ value, onChange, placeholder, type = "text", mono, style, disabled }) {
  return (
    <input
      type={type}
      value={value ?? ""}
      disabled={disabled}
      placeholder={placeholder}
      onChange={(event) => onChange(event.target.value)}
      style={{ ...inputStyle, fontFamily: mono ? "var(--font-data)" : "var(--font-ui)", ...style }}
    />
  );
}

export function Textarea({ value, onChange, placeholder, rows = 4, style, disabled }) {
  return (
    <textarea
      rows={rows}
      value={value ?? ""}
      disabled={disabled}
      placeholder={placeholder}
      onChange={(event) => onChange(event.target.value)}
      style={{ ...inputStyle, lineHeight: 1.6, ...style }}
    />
  );
}

export function Select({ value, onChange, options, disabled, style, placeholder }) {
  return (
    <select
      value={value ?? ""}
      disabled={disabled}
      onChange={(event) => onChange(event.target.value)}
      style={{ ...inputStyle, cursor: disabled ? "not-allowed" : "pointer", ...style }}
    >
      {placeholder && <option value="">{placeholder}</option>}
      {options.map((option) => {
        const optionValue = typeof option === "string" ? option : option.value;
        const optionLabel = typeof option === "string" ? option : option.label;
        return (
          <option key={optionValue} value={optionValue}>
            {optionLabel}
          </option>
        );
      })}
    </select>
  );
}

export function Toggle({ checked, onChange, label, disabled }) {
  return (
    <label
      style={{
        display: "flex",
        alignItems: "center",
        gap: 8,
        fontSize: 11,
        color: disabled ? "var(--text-faint)" : "var(--text-muted)",
        cursor: disabled ? "not-allowed" : "pointer",
      }}
    >
      <input
        type="checkbox"
        checked={!!checked}
        disabled={disabled}
        onChange={(event) => onChange(event.target.checked)}
        style={{ accentColor: "var(--accent)", width: 14, height: 14, cursor: "inherit" }}
      />
      {label}
    </label>
  );
}

export function Card({ children, style, hover, onClick }) {
  return (
    <div
      onClick={onClick}
      className={hover ? "card-hover" : undefined}
      style={{
        background: "var(--panel)",
        border: "1px solid var(--border)",
        borderRadius: 10,
        padding: 18,
        cursor: onClick ? "pointer" : "default",
        ...style,
      }}
    >
      {children}
    </div>
  );
}

/** Centred overlay panel. Closes on a click outside it and on Escape, which is what people try. */
export function Modal({ children, onClose, width = 520, style }) {
  useEffect(() => {
    const onKeyDown = (event) => {
      if (event.key === "Escape") onClose?.();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [onClose]);

  return (
    <div
      onClick={onClose}
      style={{
        position: "fixed",
        inset: 0,
        background: "rgba(3,6,12,0.72)",
        display: "grid",
        placeItems: "center",
        zIndex: 50,
        padding: 24,
      }}
    >
      {/* The cursor is reset because Card turns into a pointer for anything with an onClick, and the
          handler here exists only to stop the overlay's close from firing. */}
      <Card
        onClick={(event) => event.stopPropagation()}
        style={{ width, maxWidth: "100%", maxHeight: "88vh", overflow: "auto", cursor: "default", ...style }}
      >
        {children}
      </Card>
    </div>
  );
}

export function Pill({ children, color = "var(--text-muted)", style }) {
  return (
    <span
      style={{
        fontSize: 9,
        fontWeight: 700,
        letterSpacing: 0.6,
        textTransform: "uppercase",
        color,
        background: "color-mix(in srgb, currentColor 12%, transparent)",
        border: "1px solid color-mix(in srgb, currentColor 40%, transparent)",
        borderRadius: 20,
        padding: "3px 10px",
        whiteSpace: "nowrap",
        ...style,
      }}
    >
      {children}
    </span>
  );
}

export function SectionTitle({ title, desc, right }) {
  return (
    <div style={{ display: "flex", alignItems: "flex-end", justifyContent: "space-between", gap: 16, marginBottom: 18 }}>
      <div>
        <div style={{ fontFamily: "var(--font-display)", fontSize: 18, fontWeight: 700, letterSpacing: 0.2 }}>
          {title}
        </div>
        {desc && <div style={{ fontSize: 11.5, color: "var(--text-muted)", marginTop: 5, lineHeight: 1.6 }}>{desc}</div>}
      </div>
      {right}
    </div>
  );
}

export function Banner({ kind = "info", children, onDismiss }) {
  const color = { info: "var(--accent)", error: "var(--danger)", success: "var(--success)", warning: "var(--warning)" }[
    kind
  ];
  return (
    <div
      style={{
        display: "flex",
        alignItems: "flex-start",
        gap: 12,
        padding: "12px 14px",
        borderRadius: 8,
        background: "color-mix(in srgb, " + color + " 10%, transparent)",
        border: "1px solid color-mix(in srgb, " + color + " 40%, transparent)",
        color,
        fontSize: 11.5,
        lineHeight: 1.65,
        whiteSpace: "pre-wrap",
      }}
    >
      <div style={{ flex: 1 }}>{children}</div>
      {onDismiss && (
        <button
          onClick={onDismiss}
          style={{ background: "none", border: "none", color: "inherit", cursor: "pointer", fontSize: 14, opacity: 0.7 }}
        >
          ×
        </button>
      )}
    </div>
  );
}

export function Empty({ children }) {
  return (
    <div
      style={{
        padding: "48px 24px",
        textAlign: "center",
        color: "var(--text-faint)",
        fontSize: 12,
        border: "1px dashed var(--rail)",
        borderRadius: 10,
        lineHeight: 1.7,
      }}
    >
      {children}
    </div>
  );
}

export function Spinner() {
  return <span className="spinner" />;
}

export function Mono({ children, style }) {
  return <span style={{ fontFamily: "var(--font-data)", fontSize: 11, ...style }}>{children}</span>;
}
