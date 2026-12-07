import { AfterViewInit, Component, ElementRef, EventEmitter, Input, OnDestroy, OnInit, Output, ViewChild } from '@angular/core';
import { BrandMarkComponent } from '../brand-mark/brand-mark.component';

@Component({
  selector: 'app-welcome-dialog',
  imports: [BrandMarkComponent],
  templateUrl: './welcome-dialog.component.html',
  styleUrl: './welcome-dialog.component.css'
})
export class WelcomeDialogComponent implements OnInit, AfterViewInit, OnDestroy {
  @Input({ required: true }) imageUrl!: string;
  @Output() dismissed = new EventEmitter<void>();
  @Output() imageFailed = new EventEmitter<void>();
  @ViewChild('dialog') dialog?: ElementRef<HTMLElement>;
  @ViewChild('primary') primary?: ElementRef<HTMLButtonElement>;

  private closed = false;
  private previousOverflow = '';
  private readonly onKeydown = (event: KeyboardEvent): void => {
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      this.dismiss();
      return;
    }
    if (event.key !== 'Tab') {
      return;
    }
    const controls = this.focusable();
    if (controls.length === 0) {
      return;
    }
    const first = controls[0];
    const last = controls[controls.length - 1];
    const active = document.activeElement;
    const inside = !!this.dialog?.nativeElement.contains(active);
    if (event.shiftKey && (active === first || !inside)) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && (active === last || !inside)) {
      event.preventDefault();
      first.focus();
    }
  };

  ngOnInit(): void {
    this.previousOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    document.addEventListener('keydown', this.onKeydown, true);
  }

  ngAfterViewInit(): void {
    this.primary?.nativeElement.focus({ preventScroll: true });
  }

  ngOnDestroy(): void {
    document.removeEventListener('keydown', this.onKeydown, true);
    document.body.style.overflow = this.previousOverflow;
  }

  dismiss(): void {
    if (this.closed) {
      return;
    }
    this.closed = true;
    this.dismissed.emit();
  }

  onImageError(): void {
    this.imageFailed.emit();
  }

  private focusable(): HTMLButtonElement[] {
    const root = this.dialog?.nativeElement;
    if (!root) {
      return [];
    }
    return Array.from(root.querySelectorAll<HTMLButtonElement>('button'));
  }
}
