import { Component, input, output } from '@angular/core';
import { ManagementEvaluationLabelResult } from '../../../models';

/**
 * Today's article pairs for the accuracy check: "Are these articles reporting on the same event?"
 * Used on Needs review and on Algorithm performance.
 */
@Component({
  selector: 'app-mgmt-pair-review',
  template: ``,
})
export class PairReviewComponent {
  /** Shows the daily number of pairs setting. */
  readonly showSettings = input(false);
  /** Emits after each stored answer so the host can refresh accuracy. */
  readonly answered = output<ManagementEvaluationLabelResult>();
}
