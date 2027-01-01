import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { BrandMarkComponent } from '../brand-mark/brand-mark.component';
import { OFFICE_RESOURCE_LINKS } from '../office-nav';
import { onboardingDesks } from '../topics';

@Component({
  selector: 'app-site-footer',
  imports: [RouterLink, BrandMarkComponent],
  templateUrl: './site-footer.component.html',
  styleUrl: './site-footer.component.css'
})
export class SiteFooterComponent {
  readonly desks = onboardingDesks();
  readonly officeBranches = OFFICE_RESOURCE_LINKS;
}