import { AfterViewChecked, Component, ElementRef, Input, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { WatchClip } from '../models';

@Component({
  selector: 'app-watch-shelf',
  templateUrl: './watch-shelf.component.html',
  styleUrl: './watch-shelf.component.css'
})
export class WatchShelfComponent implements OnInit, OnDestroy, AfterViewChecked {
  @Input({ required: true }) clips: WatchClip[] = [];
  @ViewChild('dialog') dialog?: ElementRef<HTMLElement>;
  @ViewChild('closeButton') closeButton?: ElementRef<HTMLButtonElement>;

  playing: WatchClip | null = null;
  private returnFocus: HTMLElement | null = null;
  private focused = false;
  private locked = false;
  private previousOverflow = '';
  private readonly hidden = new Set<string>();
  private readonly onKeydown = (event: KeyboardEvent): void => {
    if (!this.playing) {
      return;
    }
    if (event.key === 'Escape') {
      event.preventDefault();
      event.stopPropagation();
      this.close();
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

  constructor(private sanitizer: DomSanitizer) {}

  ngOnInit(): void {
    document.addEventListener('keydown', this.onKeydown, true);
  }

  ngAfterViewChecked(): void {
    if (this.playing && !this.focused) {
      this.focused = true;
      this.closeButton?.nativeElement.focus();
    }
    if (!this.playing) {
      this.focused = false;
    }
  }

  ngOnDestroy(): void {
    document.removeEventListener('keydown', this.onKeydown, true);
    this.unlock();
  }

  showImage(clip: WatchClip): boolean {
    return !!clip.imageUrl && !this.hidden.has(clip.videoId);
  }

  hideImage(videoId: string): void {
    this.hidden.add(videoId);
  }

  play(clip: WatchClip, event: Event): void {
    this.playing = clip;
    this.returnFocus = event.currentTarget instanceof HTMLElement ? event.currentTarget : null;
    if (!this.locked) {
      this.previousOverflow = document.body.style.overflow;
      document.body.style.overflow = 'hidden';
      this.locked = true;
    }
  }

  close(): void {
    if (!this.playing) {
      return;
    }
    this.playing = null;
    this.unlock();
    const back = this.returnFocus;
    this.returnFocus = null;
    setTimeout(() => back?.focus());
  }

  frameUrl(clip: WatchClip): SafeResourceUrl | null {
    const prefix = 'https://www.youtube-nocookie.com/embed/';
    if (!clip.embedUrl?.startsWith(prefix)) {
      return null;
    }
    const id = clip.embedUrl.slice(prefix.length);
    if (!/^[A-Za-z0-9_-]{11}$/.test(id)) {
      return null;
    }
    return this.sanitizer.bypassSecurityTrustResourceUrl(`${clip.embedUrl}?autoplay=1`);
  }

  youtubeUrl(clip: WatchClip): string | null {
    const url = clip.watchUrl ?? '';
    if (url.startsWith('https://www.youtube.com/') || url.startsWith('https://youtube.com/')) {
      return url;
    }
    return null;
  }

  private unlock(): void {
    if (!this.locked) {
      return;
    }
    document.body.style.overflow = this.previousOverflow;
    this.locked = false;
  }

  private focusable(): HTMLElement[] {
    const root = this.dialog?.nativeElement;
    if (!root) {
      return [];
    }
    return Array.from(root.querySelectorAll<HTMLElement>('button, a[href]'));
  }
}
