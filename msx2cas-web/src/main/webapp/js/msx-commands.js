export function getMsxCommandInfo(info, lang) {
    const isPt = lang === 'pt';
    const type = info?.fileType || 'ASCII';
    const casName = info?.casName ? info.casName.toUpperCase() : '';

    switch (type) {
        case 'ROM':
            if (info?.suggestMegaRam) {
                return {
                    command: 'BLOAD "CAS:",R',
                    note: isPt
                        ? 'MegaROM via MegaRAM (porta 0x8E): conecte o cartucho MegaRAM no MSX e execute BLOAD "CAS:",R antes de dar Play.'
                        : 'MegaROM via MegaRAM (port 0x8E): insert your MegaRAM cartridge and run BLOAD "CAS:",R before pressing Play.'
                };
            }
            return {
                command: 'BLOAD "CAS:",R',
                note: isPt
                    ? 'ROM padrão: carregada como binário auto-executável na RAM. Digite BLOAD "CAS:",R e dê Play.'
                    : 'Standard ROM: loaded as auto-run binary into RAM. Type BLOAD "CAS:",R and press Play.'
            };
        case 'BIN':
            return {
                command: 'BLOAD "CAS:",R',
                note: isPt
                    ? 'Arquivo binário MSX: digite BLOAD "CAS:",R no BASIC e pressione Play.'
                    : 'MSX binary file: type BLOAD "CAS:",R in BASIC and press Play.'
            };
        case 'BAS':
            return {
                command: 'CLOAD  →  RUN',
                note: isPt
                    ? 'Programa BASIC tokenizado: digite CLOAD, aguarde carregar (ou use RUN "CAS:") e execute RUN.'
                    : 'Tokenized BASIC program: type CLOAD, wait for load (or use RUN "CAS:") and type RUN.'
            };
        case 'ASCII':
            return {
                command: 'RUN "CAS:"',
                note: isPt
                    ? 'Programa BASIC em texto ASCII: digite RUN "CAS:" (ou LOAD "CAS:") no MSX.'
                    : 'ASCII BASIC program: type RUN "CAS:" (or LOAD "CAS:") on your MSX.'
            };
        case 'CAS':
            return {
                command: 'BLOAD "CAS:",R  ou  CLOAD',
                note: isPt
                    ? `Imagem CAS (${casName || 'multi-trilha'}): use BLOAD "CAS:",R para jogos binários ou CLOAD / RUN "CAS:" para BASIC.`
                    : `CAS image (${casName || 'multi-track'}): use BLOAD "CAS:",R for binary games or CLOAD / RUN "CAS:" for BASIC.`
            };
        case 'TSX':
            return {
                command: 'BLOAD "CAS:",R  ou  CLOAD',
                note: isPt
                    ? 'Fita TSX (TZX 1.21): siga as instruções do jogo. O player pausará automaticamente em blocos #20.'
                    : 'TSX (TZX 1.21) tape: follow the game load prompt. Playback auto-pauses at #20 Stop-the-Tape blocks.'
            };
        default:
            return {
                command: 'RUN "CAS:"',
                note: ''
            };
    }
}
