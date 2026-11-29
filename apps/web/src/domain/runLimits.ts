/**
 * Where every agent run of a workspace stops, whichever comes first (ADR 0023), and how much its agents may write to
 * the workspace's storage in one run (ADR 0037): Settings › General.
 */
export interface RunLimits {
  maxSteps: number;
  timeoutSeconds: number;
  maxToolCalls: number;
  maxWriteMegabytes: number;
  maxWrites: number;
}

/** The limits on a run itself. */
export const RUN_STOP_KEYS = ['maxSteps', 'timeoutSeconds', 'maxToolCalls'] as const satisfies readonly (keyof RunLimits)[];
/** The limits on files agents write to the workspace's storage. */
export const RUN_WRITE_KEYS = ['maxWriteMegabytes', 'maxWrites'] as const satisfies readonly (keyof RunLimits)[];
export const RUN_LIMIT_KEYS = [...RUN_STOP_KEYS, ...RUN_WRITE_KEYS] as const;

export const RUN_LIMIT_RANGES: Record<keyof RunLimits, { min: number; max: number }> = {
  maxSteps: { min: 1, max: 20 },
  timeoutSeconds: { min: 10, max: 600 },
  maxToolCalls: { min: 0, max: 50 },
  maxWriteMegabytes: { min: 1, max: 25 },
  maxWrites: { min: 0, max: 100 },
};

/** Whether a limit is a whole number in its allowed range. */
export function limitInRange(key: keyof RunLimits, value: number): boolean {
  const range = RUN_LIMIT_RANGES[key];
  return Number.isInteger(value) && value >= range.min && value <= range.max;
}

/** Whether every limit can be saved as it is. */
export function limitsValid(limits: RunLimits): boolean {
  return RUN_LIMIT_KEYS.every((key) => limitInRange(key, limits[key]));
}
