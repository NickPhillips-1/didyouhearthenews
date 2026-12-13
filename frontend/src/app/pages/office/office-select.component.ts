import { Component, ElementRef, EventEmitter, HostListener, Input, Output } from '@angular/core';

export interface OfficeSelectOption {
  value: string;
  label: string;
}

@Component({
  selector: 'app-office-select',
  templateUrl: './office-select.component.html',
  styleUrl: './office-select.component.css',
})
export class OfficeSelectComponent {
  @Input() value = '';
  @Input() options: OfficeSelectOption[] = [];
  @Input() labelledBy = '';
  @Output() picked = new EventEmitter<string>();

  open = false;
  active = 0;

  constructor(private host: ElementRef<HTMLElement>) {}

  get currentLabel(): string {
    return this.options.find((option) => option.value === this.value)?.label ?? '';
  }

  toggle(): void {
    if (this.open) {
      this.open = false;
      return;
    }
    this.open = true;
    const selected = this.options.findIndex((option) => option.value === this.value);
    this.active = selected >= 0 ? selected : 0;
    requestAnimationFrame(() => this.placeMenu());
  }

  pick(value: string): void {
    this.picked.emit(value);
    this.open = false;
  }

  private placeMenu(): void {
    const list = this.host.nativeElement.querySelector('.list');
    if (!(list instanceof HTMLElement)) {
      return;
    }
    list.style.left = '0';
    list.style.right = 'auto';
    const overflow = list.getBoundingClientRect().right - (window.innerWidth - 8);
    if (overflow > 0) {
      list.style.left = 'auto';
      list.style.right = '0';
    }
  }

  onTriggerKey(event: KeyboardEvent): void {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp' || event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      if (!this.open) {
        this.toggle();
      }
    }
  }

  onListKey(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      this.open = false;
      return;
    }
    if (event.key === 'ArrowDown') {
      event.preventDefault();
      this.active = Math.min(this.options.length - 1, this.active + 1);
      return;
    }
    if (event.key === 'ArrowUp') {
      event.preventDefault();
      this.active = Math.max(0, this.active - 1);
      return;
    }
    if (event.key === 'Enter') {
      event.preventDefault();
      const option = this.options[this.active];
      if (option) {
        this.pick(option.value);
      }
    }
  }

  @HostListener('document:mousedown', ['$event'])
  closeOnOutside(event: MouseEvent): void {
    if (!this.open) {
      return;
    }
    if (!this.host.nativeElement.contains(event.target as Node)) {
      this.open = false;
    }
  }
}
