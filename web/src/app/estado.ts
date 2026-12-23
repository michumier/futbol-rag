import { httpResource } from '@angular/common/http';

export interface Estado {
  baseDatos: boolean;
  pgvector: string | null;
}

export const estadoResource = () => httpResource<Estado>(() => '/api/estado');
