import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { BrandMarkComponent } from '../../brand-mark/brand-mark.component';

@Component({
  selector: 'app-administrators',
  imports: [RouterLink, BrandMarkComponent],
  templateUrl: './administrators.component.html',
  styleUrl: './administrators.component.css',
})
export class AdministratorsComponent {}
