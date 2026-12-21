import { Component, Input } from '@angular/core';

@Component({
  selector: 'app-topic-mark',
  template: `
    <svg viewBox="0 0 24 24" aria-hidden="true">
      @switch (id) {
        @case ('technology') {
          <rect x="7.5" y="7.5" width="9" height="9" rx="2" />
          <path d="M12 3.75V7.5M12 16.5v3.75M3.75 12H7.5M16.5 12h3.75" />
        }
        @case ('economy') {
          <path d="M5 16.5 9.2 11l3.1 3.2L19 7.5" />
          <path d="M14.5 7.5H19V12" />
        }
        @case ('business') {
          <path d="M6 18.5V11M12 18.5V6.5M18 18.5V9.5" />
          <path d="M4 18.5h16" />
        }
        @case ('music') {
          <path d="M9 18.5a2.25 2.25 0 1 1-2.25-2.25" />
          <path d="M18 16.5a2.25 2.25 0 1 1-2.25-2.25" />
          <path d="M9 16.25V6.5l9-2v9.75" />
        }
        @case ('media') {
          <rect x="4.5" y="6.5" width="15" height="11" rx="1.5" />
          <path d="M10 10.25 14.5 12 10 13.75z" />
        }
      }
    </svg>
  `,
  host: {
    '[style.width.px]': 'size',
    '[style.height.px]': 'size'
  },
  styles: `
    :host {
      display: inline-flex;
      flex: none;
      align-items: center;
      justify-content: center;
      width: 18px;
      height: 18px;
      color: var(--topic-mark, var(--color-text-faint));
    }

    svg {
      width: 100%;
      height: 100%;
      fill: none;
      stroke: currentColor;
      stroke-width: 1.6;
      stroke-linecap: round;
      stroke-linejoin: round;
    }
  `
})
export class TopicMarkComponent {
  @Input({ required: true }) id = '';
  @Input() size = 18;
}
