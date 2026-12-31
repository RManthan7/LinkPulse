import React from 'react';

interface ToggleSwitchProps {
  id?: string;
  checked: boolean;
  onChange: (next: boolean) => void;
  label?: string;
  compact?: boolean;
}

export const ToggleSwitch: React.FC<ToggleSwitchProps> = ({
  id,
  checked,
  onChange,
  label,
  compact = false,
}) => {
  const trackSize = compact ? 'h-5 w-9' : 'h-6 w-11';
  const thumbSize = compact ? 'h-3.5 w-3.5' : 'h-4 w-4';
  const translate = checked ? (compact ? 'translate-x-4' : 'translate-x-5') : 'translate-x-0';

  return (
    <button
      id={id}
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      onClick={() => onChange(!checked)}
      className={`relative inline-flex ${trackSize} shrink-0 cursor-pointer items-center rounded-full border p-0.5 transition-colors duration-150 ${
        checked
          ? 'border-dark-primary bg-dark-primary'
          : 'border-dark-outline-variant bg-dark-surface-container-high'
      }`}
    >
      <span
        className={`inline-block ${thumbSize} transform rounded-full transition-transform duration-150 ${translate} ${
          checked ? 'bg-dark-on-primary' : 'bg-dark-on-surface-variant'
        }`}
      />
    </button>
  );
};
