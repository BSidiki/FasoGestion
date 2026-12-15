package bf.fasogestion.domain.system;

/** Statut enregistre d'un abonnement (subscriptions.status). L'etat effectif de la licence vient de v_license_status. */
public enum SubscriptionStatus { TRIAL, ACTIVE, GRACE, EXPIRED, CANCELLED }
