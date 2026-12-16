import { HttpErrorResponse } from '@angular/common/http';
import { Problem } from './models';

/** Message lisible par le commercant pour une erreur d'appel au serveur. */
export function errorMessage(err: unknown): string {
  if (!(err instanceof HttpErrorResponse)) return 'Erreur inattendue. Réessayez.';
  if (err.status === 0) {
    return "Le serveur FasoGestion ne répond pas. Vérifiez que l'ordinateur principal est allumé, que FasoGestion y est démarré et que cet appareil est sur le même réseau.";
  }
  const p = err.error as Problem | null;
  if (err.status === 400 && (!p?.code || p.code === 'BAD_REQUEST')) {
    return p?.code === 'BAD_REQUEST' && p.detail ? p.detail : 'Données invalides : vérifiez les champs obligatoires et les montants.';
  }
  if (err.status === 503) return (p?.detail ?? 'Le serveur est occupé.') + ' Réessayez dans un instant.';
  if (p?.code === 'FG012') return licenseRefusal(p);
  if (p?.detail) return p.code === 'FG011' && p.hint ? `${p.detail} ${p.hint}` : p.detail;
  if (err.status === 403) return "Vous n'avez pas la permission d'effectuer cette opération.";
  if (err.status === 404) return 'Élément introuvable.';
  return `Erreur du serveur (${err.status}). Réessayez.`;
}

/** Clé de licence refusée par la base (V9) : le message de la base dit pourquoi. */
function licenseRefusal(p: Problem): string {
  const m = p.dbMessage ?? '';
  if (/deja enregistree/.test(m)) return 'Cette clé est déjà enregistrée. Pour renouveler, demandez une nouvelle clé.';
  if (/se termine avant/.test(m)) return 'Cette clé se termine avant votre licence actuelle : elle ne peut pas la remplacer.';
  if (/expiree/i.test(m)) return 'Cette clé a expiré. Demandez une nouvelle clé à votre fournisseur.';
  if (/Formule/.test(m)) return 'Cette clé vise une formule inconnue de cette version : mettez FasoGestion à jour.';
  return 'Cette clé de licence ne peut pas être enregistrée.';
}
