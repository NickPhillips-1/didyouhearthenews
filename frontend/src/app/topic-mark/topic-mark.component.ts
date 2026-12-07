import { Component, Input } from '@angular/core';

@Component({
  selector: 'app-topic-mark',
  template: `
    <svg viewBox="0 0 24 24" aria-hidden="true">
      @switch (id) {
        @case ('politics') {
          <path d="M4 20h16" />
          <path d="M12 3.5 4.5 9h15L12 3.5z" />
          <path d="M7 9.5V20M10.5 9.5V20M13.5 9.5V20M17 9.5V20" />
        }
        @case ('world') {
          <circle cx="12" cy="12" r="7.25" />
          <path d="M4.75 12h14.5" />
          <path d="M12 4.75c2.1 2.2 3.2 4.6 3.2 7.25s-1.1 5.05-3.2 7.25c-2.1-2.2-3.2-4.6-3.2-7.25s1.1-5.05 3.2-7.25z" />
        }
        @case ('business') {
          <path d="M6 18.5V11M12 18.5V6.5M18 18.5V9.5" />
          <path d="M4 18.5h16" />
        }
        @case ('technology') {
          <rect x="7.5" y="7.5" width="9" height="9" rx="2" />
          <path d="M12 3.75V7.5M12 16.5v3.75M3.75 12H7.5M16.5 12h3.75" />
        }
        @case ('health') {
          <circle cx="12" cy="12" r="7.25" />
          <path d="M12 8.25v7.5M8.25 12h7.5" />
        }
        @case ('opinion') {
          <path d="M5.25 7.5c0-.7.55-1.25 1.25-1.25h11c.7 0 1.25.55 1.25 1.25v6.25c0 .7-.55 1.25-1.25 1.25H10.4L6.5 18.2V15H6.5c-.7 0-1.25-.55-1.25-1.25V7.5z" />
        }
        @case ('science') {
          <path d="M9.25 3.75h5.5" />
          <path d="M10.25 3.75v5.4L6.6 18.2a1.7 1.7 0 0 0 1.55 2.3h7.7a1.7 1.7 0 0 0 1.55-2.3l-3.65-9.05V3.75" />
          <path d="M8.4 14.25h7.2" />
        }
        @case ('climate') {
          <path d="M5.5 18.5c.4-6.2 4.2-10 13-13-2.6 5.4-6.2 9.2-13 13z" />
          <path d="M9 15.2c1.6-1.4 3.2-2.4 5.2-3.2" />
        }
        @case ('sports') {
          <circle cx="12" cy="12" r="7.25" />
          <path d="M8.2 5.6c1.7 2 2.5 4.2 2.5 6.4s-.8 4.4-2.5 6.4M15.8 5.6c-1.7 2-2.5 4.2-2.5 6.4s.8 4.4 2.5 6.4" />
        }
        @case ('entertainment') {
          <circle cx="12" cy="12" r="7.25" />
          <path d="m10.2 8.9 5.3 3.1-5.3 3.1z" />
        }
        @case ('education') {
          <path d="M3.5 10.25 12 6l8.5 4.25L12 14.5 3.5 10.25z" />
          <path d="M7.25 12.1v3.4c1.5 1.35 8 1.35 9.5 0v-3.4" />
          <path d="M20.5 10.25v5" />
        }
        @case ('lifestyle') {
          <path d="M7 8.25h8.25V13a3.25 3.25 0 0 1-3.25 3.25h-1.75A3.25 3.25 0 0 1 7 13V8.25z" />
          <path d="M15.25 9.4h1.4a2.15 2.15 0 0 1 0 4.3h-1.4" />
          <path d="M6.5 19.25h11" />
        }
        @case ('us') {
          <path d="M4.75 6.25h14.5v11.5H4.75z" />
          <path d="M4.75 10h6.2M4.75 13.5h6.2M10.95 6.25v11.5" />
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
      stroke-width: 1.75;
      stroke-linecap: round;
      stroke-linejoin: round;
    }
  `
})
export class TopicMarkComponent {
  @Input({ required: true }) id = '';
  @Input() size = 18;
}
