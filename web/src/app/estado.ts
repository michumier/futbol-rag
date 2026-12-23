import { recursoVivo } from './recurso';

export interface Estado {
  baseDatos: boolean;
  pgvector: string | null;
}

export const estadoResource = () => recursoVivo<Estado>(() => '/api/estado');
