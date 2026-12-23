import { Pipe, PipeTransform } from '@angular/core';

/** A server instant in the browser's own time zone and language. */
export function formatLocalTime(instant: string): string {
  return new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(
    new Date(instant),
  );
}

@Pipe({ name: 'localTime' })
export class LocalTimePipe implements PipeTransform {
  transform = formatLocalTime;
}
