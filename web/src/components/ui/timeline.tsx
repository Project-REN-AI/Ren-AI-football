// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

export interface TimelineEvent {
  readonly key: string;
  readonly title: string;
  readonly when: string;
}

/** Events in the order given, on a line with one dot each, named by `label`. */
export function Timeline({ label, events }: { readonly label: string; readonly events: readonly TimelineEvent[] }) {
  return (
    <ol aria-label={label} className="grid gap-4 border-l pl-4 text-sm">
      {events.map(({ key, title, when }) => (
        <li key={key} className="relative grid gap-1">
          <span aria-hidden="true" className="absolute top-1.5 -left-5 size-2 bg-foreground" />
          <span className="font-semibold">{title}</span>
          <span className="text-muted-foreground tabular-nums">{when}</span>
        </li>
      ))}
    </ol>
  );
}
