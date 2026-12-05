package fr.fichiers.ui

/**
 * Choix d'un fichier pour une autre app. MainActivity est en « singleTask » (une seule instance, dans la
 * tâche de Fichiers) : le choix a besoin d'une instance à lui, dans la tâche de l'app qui demande, pour lui
 * renvoyer le résultat.
 */
class PickHost : MainActivity()
