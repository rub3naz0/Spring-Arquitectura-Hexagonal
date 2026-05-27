package com.rubenazo.buscaConciertos.application.ports.in;

import com.rubenazo.buscaConciertos.application.ImportResult;

public interface ImportInputPort {
    ImportResult importStagingData();
}
