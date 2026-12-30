# DrakTracker — Objetivos e roteiro

> Nome provisório. Projeto de composição musical para Android, baseado no DrakmodPlayer.
>
> Upstream: https://github.com/LossyDragon/DrakmodPlayer

## 1. Objetivo principal

Transformar a base do DrakmodPlayer em um aplicativo que permita **criar músicas de tracker do zero em um celular**, mesmo sem conhecimento prévio de teoria musical ou comandos hexadecimais.

Preservar o player original e seus recursos de reprodução. O editor deve ser uma área independente, integrada ao aplicativo, e não uma substituição do player.

## 2. Princípios

- Interface nativa para touchscreen, confortável em telas pequenas.
- Gratuito e de código aberto, preservando as licenças e os créditos do upstream e das dependências.
- Composição simples por padrão; recursos avançados opcionais.
- Reprodução e exportação de módulos reais, não apenas de áudio renderizado.
- Fidelidade aos formatos originais: evitar conversões automáticas com perdas.
- Funcionamento offline, sem exigir conta ou servidor.
- Estabilidade, baixa latência e desempenho adequado a celulares intermediários.
- Alterações pequenas, testáveis e reversíveis; manter a reprodução existente funcionando.

## 3. Experiência de uso

### Modo simples (prioridade)

- [ ] Criar projeto vazio ou a partir de um modelo de bateria, baixo e melodia.
- [ ] Teclado musical virtual com audição instantânea das notas.
- [ ] Piano roll com adição, remoção, movimentação e ajuste de duração por toque.
- [ ] Escalas opcionais destacadas e sugestões de acordes para iniciantes.
- [ ] Sequenciador de bateria por passos.
- [ ] Instrumentos prontos, com samples originais ou de licença compatível.
- [ ] Mixer gráfico com volume, panorama, mute, solo e osciloscópios.
- [ ] Controle de andamento, reprodução em loop e posição no pattern.
- [ ] Desfazer/refazer e salvamento automático de projetos.
- [ ] Tutorial curto e interativo para criar a primeira música.

### Modo clássico (progressivo)

- [ ] Grade de patterns com notas, instrumentos, volume e efeitos.
- [ ] Lista de ordens e organização de patterns reutilizáveis.
- [ ] Inserção de comandos por nome e descrição, além da notação hexadecimal.
- [ ] Editor de samples: corte, loop, volume, normalização e afinação.
- [ ] Envelopes e controles de instrumentos conforme o formato.
- [ ] Portamento, vibrato, arpejo e demais efeitos, implementados e testados por formato.

Ambos os modos precisam representar o mesmo projeto. Ao abrir no modo clássico, as notas do piano roll não devem ser alteradas silenciosamente; se um recurso não puder ser representado no formato escolhido, o aplicativo deve avisar.

## 4. Arquitetura proposta

| Camada | Responsabilidade |
|---|---|
| Player existente | Conservar reprodução, biblioteca, osciloscópios e configurações de áudio |
| Modelo de composição | Música, canais, ordens, patterns, linhas, notas, instrumentos e samples |
| Editor Compose | Piano roll, teclado, sequenciador, mixer e editor clássico |
| Transporte de áudio | Play, pause, seek, loop, sincronização e prévia de notas |
| Serialização | Leitura e escrita dos formatos de módulo, com validação |
| Projetos | Salvamento local, recuperação, desfazer/refazer e importação/exportação |
| Testes | Compatibilidade, fidelidade, robustez e desempenho |

### Estratégia técnica inicial

- [ ] Auditar a árvore do fork, dependências, JNI, configuração Gradle e pipelines existentes.
- [ ] Manter o fluxo de reprodução atual isolado do estado editável.
- [ ] Reutilizar Kotlin, Jetpack Compose e a infraestrutura de áudio existente quando apropriado.
- [ ] Usar libopenmpt/libxmp para reprodução e validação; não pressupor que a API de reprodução ofereça edição ou exportação.
- [ ] Implementar um modelo editável independente e serializadores por formato.
- [ ] Começar pela prévia de um módulo serializado; evoluir para edição durante a reprodução sem reiniciar o áudio, após validar a abordagem.
- [ ] Executar processamento de arquivos e preparação de áudio fora da thread de interface; não bloquear callbacks de áudio.
- [ ] Utilizar o Storage Access Framework para importar e exportar arquivos.
- [ ] Registrar a origem das dependências e dos samples incluídos.

## 5. Formatos e prioridades

| Formato | Prioridade de criação/exportação | Direção |
|---|---|---|
| MOD | Inicial | Primeiro exportador, escopo clássico de 4 canais |
| XM | Alta | Formato principal para composições com instrumentos, envelopes e mais canais |
| S3M | Posterior | Suporte aos recursos de PCM; FM/AdLib em etapa própria |
| IT | Posterior | Instrumentos, envelopes e comportamentos específicos do Impulse Tracker |
| WAV | Complementar | Renderização da composição para compartilhar e ouvir |
| Projeto interno | Inicial | Estado editável, recuperação e recursos ainda não exportáveis |

O suporte de reprodução existente deve permanecer disponível. Importar um módulo não implica que todo efeito possa ser editado ou salvo com fidelidade. Conversões entre formatos devem ser explícitas, com avisos e cópia separada.

Os limites de cada formato devem ser aplicados conforme suas especificações; não truncar canais, samples ou notas sem informar o usuário. Não prometer melhoria de qualidade sonora apenas pela conversão de formato ou aumento de profundidade de bits.

## 6. Roadmap

### v0.1 — Fundação
- [ ] Preparar o fork, nome provisório e identidade visual própria.
- [ ] Compilar uma versão limpa do player e criar baseline de testes.
- [ ] Adicionar navegação para a área de composição.
- [ ] Criar modelo de projeto e persistência local.
- [ ] Preparar testes unitários e integração contínua sem alterar o comportamento do player.

### Melhorias extras no player (paralelas ao roadmap)
- [ ] Atualizar Material 3 / Material 3 Expressive para a versão mais recente **estável e compatível** com o BOM, Gradle e Kotlin do fork; verificar changelog e dependências antes de mudar.
- [ ] Aplicar os componentes Expressive onde fizer sentido, preservando tema dinâmico, AMOLED e acessibilidade.
- [ ] Tornar a área de controles do player recolhível por gesto vertical e botão explícito, para ampliar a visualização de patterns/notas e osciloscópios.
- [ ] Manter controles essenciais acessíveis no estado compacto; permitir expandir novamente sem pausar a música, perder a posição ou sair da visualização.
- [ ] Validar em retrato e paisagem, com navegação por gestos, teclado e diferentes tamanhos de tela; testar conflito com a rolagem dos patterns.

### v0.2 — Primeira música
- [ ] Criar instrumento básico, teclado virtual e prévia de áudio.
- [ ] Criar sequenciador de 4 canais e patterns editáveis.
- [ ] Adicionar play/pause, tempo, loop e mixer.
- [ ] Salvar e reabrir um projeto.
- [ ] Exportar MOD válido, com samples e notas tocáveis.

**Entrega mínima:** criar uma música original com bateria, baixo e melodia pelo celular, salvá-la e reproduzi-la em outro player.

### v0.3 — Composição intuitiva
- [ ] Piano roll sincronizado com os patterns.
- [ ] Sequenciador de bateria e organização da música.
- [ ] Desfazer/refazer, instrumentos prontos e tutorial.
- [ ] Adaptar a interface ao uso em retrato e paisagem.
- [ ] Testar em aparelho real (incluindo Moto G34, quando disponível).

### v0.4 — XM
- [ ] Leitura e exportação XM.
- [ ] Samples de 8/16 bits, loops, mapeamento de notas e envelopes.
- [ ] Efeitos essenciais e aumento gradual da quantidade de canais.
- [ ] Testar arquivos exportados no DrakMOD, OpenMPT e MilkyTracker.

### v0.5 — S3M e IT
- [ ] Implementar serializadores e semântica própria de cada formato.
- [ ] Validar afinação, panning, slides, vibrato e note-off.
- [ ] Adicionar recursos avançados de instrumentos do IT.
- [ ] Testar compatibilidade com players independentes.
- [ ] Documentar recursos implementados, parciais e não suportados.

### v1.0 — Estabilidade
- [ ] Refinar interface e acessibilidade.
- [ ] Corrigir perdas de áudio, clipping, travamentos e erros de persistência.
- [ ] Otimizar uso de CPU, memória e bateria com medições.
- [ ] Consolidar documentação, testes e distribuição de APK.
- [ ] Publicar matriz de compatibilidade real dos formatos suportados.

### Progresso de implementação — editor inicial

- Implementado em código: aba Criar independente do estado do player, modelo editável,
  rascunho local automático, arquivos de projeto JSON via SAF e undo/redo (40 estados).
- Implementado em código: teclado de três oitavas com prévia PCM, grade de quatro canais,
  piano roll de uma oitava por vez, até 16 patterns de 64 linhas, ordem editável,
  BPM, loop e mixer de volume/mute.
- Implementado em código: quatro samples sintetizados pelo próprio projeto, exportação
  ProTracker MOD M.K. e reprodução de uma cópia do projeto pelo motor existente.
- Testes automatizados adicionados para cabeçalho MOD, samples, notas e tempo, ordem,
  mixer, persistência JSON, limites e prévia PCM. Aguardando CI e validação no aparelho.
- Limitações atuais: notas melódicas ocupam uma linha; duração/arrastar, solo/pan,
  edição durante a reprodução, importação de módulos e XM/S3M/IT ainda pendentes.
  A prévia é atualizada ao pressionar Play novamente. O rascunho não modifica músicas
  existentes; o cabeçalho MOD usa apenas 20 caracteres ASCII no título.

### Atualização — downloads, player e arranjo

- Downloads: seletor explícito The Mod Archive, Random por fonte (Modland por catálogo;
  Scene.org por resultados disponíveis), sem chave nas duas fontes públicas.
- Nomes: mantém Unicode; substitui caracteres inválidos de forma consistente em pastas e
  arquivos, procura nomes antigos normalizados e tenta busca de artista sem acentos/pontuação
  quando a pesquisa exata do ModArchive não retorna resultados.
- Ao baixar sem pasta autorizada, abre o seletor Android e retoma o download após a escolha.
  O navegador também abre módulos avulsos de qualquer pasta sem trocar a biblioteca.
- Player: faixa de gesto arredondada, sem ripple, com cor primária ao tocar/arrastar;
  limite de zoom da largura dos patterns passa de 3× a 4× sem aumentar o limite das linhas.
- Editor: duplicar patterns e organizar a ordem (repetir, mover e remover entradas),
  com undo/redo e exportação MOD. Testes adicionados para nomes e arranjo.
- Validação: compilação anterior passou, mas a CI parou no estilo Kotlin; correções
  incorporadas nesta atualização. As novas mudanças ainda precisam de CI e aparelho real.

### Editor tracker em paisagem

- A aba Criar trava a orientação em paisagem e libera a orientação anterior ao sair.
  A barra de navegação e o mini-player não ocupam espaço no editor.
- Grade clássica de 64 linhas em hexadecimal, quatro canais e colunas nota/instrumento/FX.
  Seleção direta por toque; pressionar e segurar a célula abre os comandos de efeito.
- Piano de duas oitavas visíveis, teclas brancas/pretas, navegação pelas três oitavas MOD,
  prévia imediata ao tocar, modo REC e avanço configurável do cursor.
- Instrumentos selecionáveis por nota, sustentação, corte e efeitos MOD reais (com presets
  e entrada hexadecimal); mantém a leitura dos projetos anteriores.
- Transporte, mixer, ordem, undo/redo, exportação e projetos preservados. A linha tocada
  é realçada durante a prévia. Editar não altera a prévia até apertar Play novamente.
- Testes de serialização e comandos MOD adicionados; aguardando CI e teste no Android.

### Instrumentos e samples editáveis

- Até 31 slots MOD, com quatro instrumentos de fábrica e até 27 samples próprios.
- Importação RIFF/WAV PCM de 8/16/24/32 bits e float de 32 bits, mono/estéreo,
  conversão para PCM assinado de 8 bits mono e taxa Amiga C3 (8287 Hz).
  Cada sample tem limite de 131.070 bytes; WAV original não é alterado.
- Editor com visualização de onda, seleção de início/fim alinhada a palavras MOD,
  normalização, recorte, loop, nome, volume, mute e afinação fina.
- Audição do sample, duplicação dos sons de fábrica para edição, substituição de WAV,
  exclusão de samples não utilizados e atualização das referências dos slots seguintes.
- Samples são incorporados aos arquivos de projeto e à exportação MOD; piano e mixer
  selecionam os instrumentos importados. Undo/redo preserva referências e dados.
- Testes de importação PCM, serialização, edição de samples e bytes do MOD adicionados.
  A validação em Android/players independentes ainda é necessária.
- CI anterior (#7): APK, kotlinter e testes passaram; Android Lint encontrou 344
  traduções faltantes do player original. Os recursos localizados do editor foram
  separados; o restante mantém fallback inglês, sem desabilitar a checagem global.

## 7. Critérios de aceitação

- O player original continua abrindo e reproduzindo seus módulos.
- Um iniciante consegue criar, ouvir, salvar e reabrir sua primeira música sem inserir nem um comando hexadecimal.
- Os formatos anunciados para exportação abrem corretamente em pelo menos dois players independentes, quando disponíveis.
- Ordem, patterns, notas, samples, loops e andamento são verificados em testes de exportação e reimportação.
- Exportações inválidas ou com recursos incompatíveis geram mensagens claras.
- O original importado nunca é sobrescrito sem ação explícita do usuário.
- Os testes de áudio incluem silêncio, notas isoladas, polifonia, loops, clipping e mudanças de volume.
- A CI verifica ao menos compilação, testes do modelo e serializadores; APKs são testados também no aparelho real.
- Recursos só são marcados como concluídos após implementação e teste.

## 8. Fora do escopo inicial

- Substituir integralmente o motor de áudio original.
- Implementar todos os formatos aceitos na reprodução como formatos editáveis.
- Clonar interfaces proprietárias ou incluir músicas/samples sem autorização.
- Adicionar plugins VST, serviços online ou uma DAW profissional completa antes do editor básico.

## 9. Primeira tarefa ao receber o fork

Inspecionar o código e a licença do upstream; registrar a revisão base; construir e testar o player; definir o modelo editável; implementar uma tela de composição mínima sem interferir no player. Atualizar este documento conforme os recursos forem realmente concluídos.

---

**Prioridade absoluta:** criar música de forma simples no Android, com exportação de módulos reais e liberdade para aprender os recursos avançados aos poucos.

### Revisão do editor após o primeiro teste em paisagem

- A primeira célula é editável como qualquer outra; o BPM padrão não aparece
  como efeito F7D no projeto. O exportador preserva os efeitos escritos pelo usuário
  e insere o comando de tempo em um slot livre, ou usa o Fxx explícito.
- Toque e toque longo são resolvidos pela posição real na grade, incluindo células
  ainda não selecionadas. A janela de FX edita a célula pressionada.
- A seleção do instrumento do piano é independente do cursor. Trocar instrumento
  permite ouvi-lo e gravar novas notas sem modificar notas existentes; Aplicar INS
  altera explicitamente o instrumento da nota selecionada.
- Colunas alinhadas e ícone separado para reiniciar a prévia.
- A CI #9 passou compilação debug, estilo Kotlin, testes e Android Lint; a revisão
  acima precisa de nova CI e teste de gesto/áudio em aparelho real.

| Recurso de composição | Situação |
|---|---|
| Grade MOD de 4 canais, piano, REC, cursor, efeitos hex e ordem | Implementado; ajustes de uso em validação |
| Projetos locais, recuperação automática, undo/redo e exportação MOD | Implementado; teste de interoperabilidade pendente |
| Samples WAV, editor de onda, loop/afinação e mixer de volume/mute | Implementado; teste no Android pendente |
| Prévia de música e piano | Parcial: renderiza MOD para player, sem edição ao vivo ou piano polifônico |
| Edição em bloco, copiar/colar, transposição e navegação refinada | Pendente |
| Piano roll sincronizado, sequenciador de bateria e ajuda para iniciantes | Pendente |
| Abrir e editar módulos existentes, importar samples de módulos | Pendente |
| Mais canais, XM, S3M e IT editáveis, envelopes e efeitos específicos | Pendente |
| Exportar WAV, mixagem avançada, testes de fidelidade e desempenho | Pendente |

### Edição em blocos, transporte e descoberta de formatos

- Seleção retangular inclusive por duas células, com realce na grade, copiar, recortar,
  colar entre patterns, apagar e transpor ±1/±12 semitons. O bloco preserva notas,
  instrumentos (inclusive os implícitos no canal), sustentação e FX; colagem fora
  dos limites e transposição fora das oitavas MOD são recusadas sem truncamento.
- Play ignora repetição rápida, bloqueia nova carga enquanto a prévia está sendo
  carregada e reinicia o módulo já carregado se o projeto não mudou. O indicador
  ocupa altura fixa para não deslocar a grade.
- Catálogos deixam de bloquear formatos pelo nome; validação independente tenta
  OpenMPT e libxmp sem alterar o motor ativo e a reprodução usa o outro motor
  caso o preferido não decodifique o módulo. Modland/Scene.org têm uma lista
  ampliada de extensões (incluindo MO3, OXM, J2B, SFX, DSYM, XMF e formatos
  compactados), e Modland aceita nomes Amiga como mod.Nome. O formato precisa ser aceito por
  um decoder real; AHX/HVL não ganham um novo decoder por esta mudança.
- CI da revisão anterior (#10) passou APK debug, kotlinter, testes e Android Lint.
  A revisão atual adiciona testes de blocos e ordem dos decoders; aguarda CI e
  validação no aparelho.

### Expansão multiformato e composição avançada

- Modelo editável de 4–32 canais, 128 patterns e até 31 instrumentos. A diminuição
  de canais é recusada quando apagaria notas, instrumentos ou efeitos; a grade
  rola horizontalmente. Projetos existentes continuam usando quatro canais.
- Importador MOD de 31 slots e 4–32 canais, com notas, comandos, memória de
  instrumento, ordem, loops, afinação e slots vazios. Importação do MOD atual
  pelo menu Criar; mantém o arquivo original intacto. MOD de 15 slots,
  períodos não padronizados e variantes exóticas são recusados explicitamente.
- Exportadores iniciais XM 1.04, S3M PCM (até 16 canais) e IT PCM sample-based,
  com as representações atuais do projeto. Comandos MOD incompatíveis com
  S3M/IT são recusados; as semânticas de efeitos, panning e fontes de áudio
  variam nos formatos. Não equivalem a editores XM/S3M/IT completos.
- Exportação WAV estéreo PCM16/44,1 kHz por um contexto independente OpenMPT,
  limitada a 10 minutos por renderização e sem interromper a reprodução ativa.
- Piano multitoque de até 8 vozes, glissando, gravação de acordes em canais
  consecutivos e destaque de escalas; MIDI 1.0 por dispositivo conectado ao
  Android, com faixa atual de três oitavas. Requer teste de latência no aparelho.
- Piano roll de uma oitava e sequenciador de passos compartilham a mesma
  grade de patterns. Guia rápido e sugestões de acordes por escala. Controle visual de volume Cxx, presets de panorama e
  visualização de canais ao vivo reutilizando osciloscópios/solo/mute do player.
- Biblioteca original de oito samples sintetizados, inversão da onda e
  captura de 3 segundos pelo microfone mediante permissão explícita.
- Prévia automática opcional com debounce e recarga na posição atual:
  ainda pode causar interrupção breve no áudio; edição sem recarregar
  o decoder continua pendente.
- Testes unitários adicionados para MOD round-trip, canais, cabeçalhos,
  delta PCM XM, S3M/IT, samples e MIDI. Modelos independentes dos layouts
  básicos foram aceitos pelo libopenmpt desktop; a CI desta revisão e o
  aparelho devem validar a implementação Kotlin/JNI efetiva.
- Ainda a desenvolver: importação XM/S3M/IT sem perdas, modelos de instrumentos
  com envelopes, samples de 16 bits, outros efeitos específicos, suporte AHX/HVL
  por decoder próprio, controle de volume/pan de canal sem recarga, tutorial
  interativo completo, otimização e testes de Android/compatibilidade.

### Segunda expansão: formatos editáveis e ajustes ao vivo

- A abertura detecta MOD, XM 1.04, S3M PCM e IT sample-based pelo conteúdo. O
  importador aceita patterns de 64 linhas, até 31 samples PCM mono de 8 bits e
  o conjunto de comandos traduzível para o modelo atual. Rejeita dados
  incompatíveis (envelopes, multisample, compactação, instrumentos IT,
  volumes e efeitos simultâneos, canais/pan não representados, notas fora
  das três oitavas), módulos truncados e demais casos não representáveis.
- O formato do projeto é persistido no JSON; a prévia e exportação WAV usam
  esse formato. Seletor de MOD/XM/S3M/IT, velocidade inicial dos formatos
  nativos e frequência linear/amiga para XM nas configurações.
- Mudanças pequenas de nota, instrumento e volume Cxx em MOD criado no
  editor podem atualizar as células do OpenMPT sem recarregar o módulo.
  Alterações estruturais, comandos avançados ou outros backends ainda
  usam recarga na mesma posição. Não há garantia de áudio sem interrupção
  de callback durante a atualização.
- Mixer de reprodução OpenMPT: volume global e panorama atuais de cada
  canal, sem recarga. Efeitos e nova reprodução podem redefinir esses
  ajustes; são controles de audição, não gravação permanente no projeto.
- Tutorial guiado em seis etapas com botão para abrir os controles
  correspondentes. Testes de importação/exportação nativa, rejeição de
  formatos incompatíveis e atualização segura de células.
- A primeira CI da expansão anterior gerou o APK debug, mas o kotlinter
  falhou. Os erros de estilo reportados foram corrigidos; esta expansão
  precisa de confirmação da CI e teste real de áudio.
- Pendências: editor nativo de 16 bits, samples estéreo, envelopes,
  colunas de volume e efeitos independentes, patterns com tamanhos
  variados, anotações de todos os formatos e AHX/HVL com decoder dedicado.


### PCM de 16 bits

- Samples mono PCM de 16 bits são armazenados sem truncar os bytes no JSON e
  na exportação XM/S3M/IT. Importação de WAV e gravação em projetos nativos
  utilizam 16 bits (mantendo a reamostragem para a taxa do editor); audição usa
  a resolução original, o editor de onda usa uma representação reduzida.
- Operações de corte, reversão e normalização preservam o tamanho do frame.
  Exportação MOD recusa samples de 16 bits; não os rebaixa silenciosamente.
- A primeira CI da segunda expansão detectou acesso protegido a CPattern;
  a atualização usa GetpModCommand, API pública do OpenMPT. Testes de
  round-trip PCM16 adicionais.

### Coluna de volume independente

- XM/S3M/IT usam um campo VOL de 0–64 por célula independente de FX.
  Importação e exportação preservam simultaneamente volume e comando
  compatível. As operações de bloco, redimensionamento e limpeza preservam
  os valores. A grade mostra a coluna adicional e permite removê-la.
- MOD mantém Cxx, e a conversão é recusada se ambos os campos precisarem
  ocupar o mesmo slot de efeito. Samples PCM16 continuam exigindo formato
  nativo. Testes de ambas as colunas e de edição de blocos acrescentados.

- CI #16: assembleDebug, testes unitários (incluindo round-trips PCM16) e
  Android Lint passaram; apontamentos de formatação Kotlin tratados no lote
  seguinte. A nova versão com coluna VOL precisa de nova CI.
- AHX/HVL: o replayer HivelyTracker upstream foi identificado. A rotina de
  parsing lê comprimentos e offsets do arquivo antes de validá-los; a
  integração em catálogos online depende de um validador limitado a buffers,
  testes de arquivos inválidos e uma implementação de backend dedicada.

### Expansão do editor nativo (dezembro de 2026)

- XM e IT: patterns de 1–256 linhas no modelo e importação/exportação;
  seletor de tamanhos usuais no editor. Encurtar um pattern com eventos
  nas linhas removidas é bloqueado. MOD e S3M permanecem com 64 linhas.
- Notas: faixa completa de notas representáveis por XM, S3M e IT, mantendo
  a codificação antiga dos projetos MOD. Piano, MIDI, seleção de blocos,
  transposição e a grade usam o limite do formato selecionado.
- FX: comandos nativos XM e S3M/IT podem ser editados por código; comandos
  que não têm tradução MOD fiel não são descartados. A conversão entre
  formatos é bloqueada quando não pode preservar os dados.
- XM: envelopes de volume e panorama, sustain, loop, fadeout e parâmetros
  de vibrato/afinação preservados. Pontos, sustain e fadeout editáveis.
  Até 16 samples por instrumento com mapeamento de notas e oitavas; a
  pré-audição escolhe a camada atribuída à tecla. OFF para release.
- S3M/IT: samples PCM estéreo de 8/16 bits e importação de WAV estéreo;
  operações de sample preservam os frames e exportação usa os canais
  planares do formato. A audição rápida do editor ainda é mono; o player
  nativo reproduz o arquivo exportado. CUT nativo e OFF no IT.
- Persistência: serializar gravação/limpeza da fila evita uma gravação
  atrasada sobrescrever o estado apagado.
- Testes: round-trips de notas extremas, patterns variáveis, comandos
  nativos, envelopes, keymaps e PCM estéreo. CI e testes em aparelho
  continuam sendo as condições para considerar o lote validado.

### Pendências reais e próximos passos

- IT: modo instrumento (NNA/DCT/DCA, envelopes e keymaps), samples
  comprimidos, taxas e parâmetros nativos não cobertos pelo subconjunto.
- XM: afinação de precisão completa, loops ping-pong e algumas colunas de
  volume especiais; controles gráficos de vibrato e loop de envelope.
- AHX/HVL: o validador estrutural independente já foi escrito e testado
  em Linux com ASan/UBSan (200.000 mutações determinísticas, truncamentos,
  offsets inválidos e instrumentos). Consulte
  `renderer/src/main/cpp/hively/hively-validator.cpp` e
  `tools/tests/hively-validator-test.cpp`. O código upstream
  [HivelyTracker](https://github.com/pete-gordon/hivelytracker) ainda não
  faz parte do aplicativo: a experiência isolada detectou shifts de
  inteiros negativos via UBSan nas tabelas de ondas. Seus índices e
  aritmética durante a reprodução precisam de auditoria adicional, assim como duração, seek, subsongs e
  visualização. O validador sozinho não torna AHX/HVL reproduzíveis.
- Teste de toque, áudio, rotação, desempenho e persistência no Android
  físico, especialmente com músicas longas e instrumentos grandes.

### Ideias para uma próxima fase

- Modo aula: guia musical com exercício, notas sugeridas e explicação de FX.
- Sintetizador chiptune integrado com edição de onda e modulação.
- Gerador de ritmos e harmonias, sempre editáveis como patterns normais.
- Arranjo visual de música, automação de efeitos e exportação de stems.
- Editor gráfico de envelopes e análise espectral dos samples.
- Remix não destrutivo de módulos compatíveis em um novo projeto.

### Correções de toque e ferramentas de composição

- O cursor é lido no instante da entrada (pattern, linha, canal e instrumento),
  não de uma composição visual anterior. Cada dedo permanece na tecla inicial
  até soltar; o avanço acontece somente ao terminar a entrada. A seleção
  manual não é desfeita por um release atrasado. Testes de regressão cobrem
  repetições rápidas, acordes, seleção e limite de linhas.
- Grade: cada célula recebe a seleção e o long press pelas próprias
  coordenadas, em vez de inferir o canal pela largura da tela.
- Sintetizador original SINE/TRIANGLE/SAW/PULSE/NOISE com PWM, harmônicos,
  decaimento e gráfico. Gera sample real editável e exportável.
- Gerador de bases: tonalidade maior/menor, três ritmos, bateria quando
  disponível, baixo e arpejo; sempre adiciona outro pattern.
- Análise de magnitude espectral do sample, gráfico de envelope XM editável
  por toque, linha visual de ordens e importação para remix como cópia.
- Exportação WAV por canal: renderização offline com mute de outros canais
  pelo OpenMPT, sem tocar no módulo ativo. Arquivos gerados via SAF.
- CI: lock compartilhado por ABIs durante a aplicação do patch OpenMPT.
- Ainda não equivale a um DAW completo: equalizador em tempo real,
  espectrograma temporal, automação e AHX/HVL playback, assim como modo
  instrumento IT, continuam pendentes. Validação física e CI necessárias.

### Ferramentas adicionais

- EQ de graves/médios/agudos no callback de áudio (OpenMPT e libxmp),
  com bypass exato em 0 dB, margem de ganho, e suporte PCM16/32 mono/estéreo.
  Eco de 180 ms com mix ajustável (0–30%). Teste DSP no host cobre
  bypass, atenuação, isolamento entre canais e a posição do eco.
- Fade volume por bloco, sem sobrescrever efeitos MOD incompatíveis;
  XM/S3M/IT usam a coluna de volume independente.
- Espectrograma temporal de samples, edição de loops de envelope e
  parâmetros de vibrato XM.
- Ainda pendentes: backend HivelyTracker completo, modo instrumento IT,
  espectrograma do mix ao vivo, outros efeitos temporais e validação no
  dispositivo. EQ durante playback não entra na renderização offline.

### Compositor adaptativo

- Orientação do compositor persistida nas configurações: automática (segue
  o sistema), vertical ou horizontal; a orientação anterior é restaurada ao
  sair do compositor. A atividade já trata mudanças de configuração sem
  recriar o player.
- Layout compacto com duas barras de edição, controles principais
  prioritários, piano de uma oitava, linhas de 30 dp, seleção de instrumentos
  horizontal e mixer de uma coluna. Em telas largas, duas oitavas, uma barra
  de edição, instrumentos lado a lado e mixer de duas colunas.
- Corrigido acompanhamento automático da linha durante REC, rolagem da
  grade quando o modo clássico não está visível, faixa de notas no topo do
  teclado e excesso de entradas de undo ao ajustar volume do mixer.
- Testes de geometria das duas orientações, limites de oitavas por formato
  e revelação do canal selecionado. Validação física de toque/rotação e
  desempenho continua necessária.

### Player: downloads e visão geral de canais

- Downloads e catálogos públicos usam um cliente sem credenciais do ModArchive,
  com seguimento explícito de 301/302/303/307/308, limite de oito saltos,
  detecção de ciclos, HTTPS e leitura limitada do corpo final. A Scene.org usa
  o espelho oficial HTTPS (get:fi-https) sem alterar IDs/histórico. O arquivo parcial
  continua sujeito à validação independente de OpenMPT e libxmp.
- MUS é uma extensão ambígua: o catálogo a aceita, mas um arquivo Doom MUS
  (assinatura MUS + 0x1A) necessita de outro tipo de decoder. O erro distingue
  essa assinatura de HTML e de módulos que nenhum dos decoders reconhece.
  A confirmação de uma variante MUS específica requer o arquivo original.
- Na paisagem, o botão com a quantidade de canais alterna para uma visão de
  notas compacta que cabe na largura disponível (inclusive 32 canais). O zoom
  tradicional alcança 0,25 em paisagem; o modo completo continua exibindo FX e INS.
- A configuração de chave ModArchive existente fica mascarada e as exceções
  HTTP da API já não exibem a URL com a credencial. O fork continua exigindo
  uma chave própria autorizada, sem reutilizar segredos do APK upstream.
- Testes de redirecionamentos, ciclos, assinaturas e geometria foram adicionados.

### Reprodução imersiva e acesso público ao ModArchive

- Enquanto a música toca na tela do player, oculta somente a barra de navegação
  do Android; o gesto a partir da borda mostra os botões temporariamente.
  Pausar, sair ou abrir diálogos restaura a navegação normal.
- Sem chave, a aba Downloads oferece o site público do ModArchive e a entrada
  de uma URL de música (página de módulo ou link direto oficial). O app extrai
  um único ID numérico, gera a URL HTTPS pública, solicita a pasta se necessário
  e valida o arquivo pelos dois decodificadores. Não utiliza a API XML nem chaves
  do aplicativo original. A busca e a seleção aleatória avançada no aplicativo
  continuam condicionadas a uma chave autorizada.
- Links diretos sem metadados usam nomes identificados pelo ID, evitando colisões
  e preservando a extensão quando conhecida; o navegador local aceita o conteúdo
  mesmo quando a página não informa o nome original.


### Descoberta e metadados do player

- Downloads reorganizado em catálogo, busca, aleatório e descoberta por ano;
  links manuais do ModArchive continuam opcionais no menu, sem ocupar a tela.
- Scene.org usa buscas por ano e extensão (XM/IT/S3M/MOD/MPTM), filtradas
  estritamente por `/parties/YYYY/`. O ano é do evento arquivado, não uma
  data de composição confirmada. Resultados e Random reutilizam cache de
  15 minutos; a cobertura depende dos resultados da API de busca.
- Mais músicas do artista via ID oficial ModArchive ou correspondência exata
  no índice Modland. Avatares do ModArchive, quando informados, e ícone
  genérico nos demais casos. Scene.org sem autoria confirmada mostra
  "Artista não informado"; link para o arquivo original.
- Licença ausente é explicitamente desconhecida, não uma licença livre. Não
  inferir autor ou data a partir do nome de arquivo.
- Modo compacto de 32 canais conserva cores por instrumento (memória dentro
  do pattern), e distingue a linha ativa. Rotação e redirecionamento Scene.org
  relatados funcionando pelo usuário; botão de rotação não será acrescentado.
- Demozoo é uma opção futura para metadados, lançamentos modernos e autores;
  passou a exigir chave autorizada em novembro de 2026. Nenhum bypass de
  chaves ou scraping automático do ModArchive. A consulta pública `q=2026 .xm` foi verificada no navegador com três resultados de eventos de 2026. Testar no aparelho: busca
  anual, avatares e player compacto; a CI precisa validar o lote.

### Rádio, favoritos e índice completo Scene.org

- Substituída a busca anual parcial pelo índice público `ls-lR.gz` oficial.
  Cache diário em memória/disco, fallback ao último índice válido e caminhos
  de eventos reais; arquivos temporários removidos após falha.
- Filtros de formato e tamanho, navegação por ano, Random e rádio contínua
  para a Scene.org, com seleção sem repetição imediata quando há alternativas.
- Rádio antecipa até duas próximas faixas e mantém histórico curto, sem
  manter uma fila enorme. Encerrar rádio impede reposição automática; a
  música atual e as faixas já enfileiradas não são interrompidas.
- Ouvir online usa cache privado (20 MiB por módulo, alvo 160 MiB no total,
  preservando os arquivos da fila), validação nativa e sem exigir pasta.
  Download permanente ainda utiliza a pasta escolhida pelo usuário.
- Favoritos persistentes por catálogo, independentes de downloads e chave
  da ModArchive. Não há rankings inventados ou autores inferidos.
- Testes de índice, filtros, identidade dos favoritos e repetição da rádio.
- Próximos objetivos: novas APIs documentadas e autorizadas, estações
  Modland/ModArchive, favoritos de artistas, playlists inteligentes,
  rankings reais, visualizadores e exploração por samples.

### Discovery radio, Demozoo and release signing

- Demozoo uses the documented v1 production API, with a user-supplied,
  device-encrypted Android Keystore credential. No token in the source or APK.
  Requests are serialized with at least 1.1 seconds between starts. Title
  search is exact, and year/author use the official filters.
- Only direct module links on known archives are eligible; ZIP packs, audio
  renders and unrelated links are skipped. Unknown file sizes are not guessed.
- Radio stations for Modland (bounded reservoir), ModArchive, Demozoo,
  favorites, recent and most played. ModArchive requires its own API key.
- Favorite artists, personal listening history with most-played and recent
  smart lists; count playback starts rather than prefetch.
- Similar-sample discovery uses exact normalized sample/instrument names
  from available catalogue metadata in favorites/listening history; it is
  not a waveform fingerprint or a global audio similarity search.
- Live spectrum uses real post-EQ PCM, captured only when the view is open,
  with an FFT on a background thread. Existing view ordinals are preserved.
- Signing workflow accepts the four existing GitHub Actions secrets; signing
  material is private and not committed. Fork releases use their own certificate.

### Compact player details

- The landscape overview defaults to note, instrument, primary effect and
  secondary/volume effect when present. Narrow channels stack fields without
  losing effect-only events; wider channels retain a single-line layout.
- The INS/FX chip switches to notes-only on demand. Instrument colors remain
  visible in both modes. Full-size columns also reserve space for both effects.
- Fixed generic discovery preference decoding so the new feature batch can
  compile. CI and actual device legibility must still be verified.

### Local sample fingerprints and additional replay formats

- Sample discovery compares exact canonical decoded PCM fingerprints from already
  played uncompressed mono MOD and XM files, including XM delta decoding and
  cross-format 8/16-bit equivalence. No samples or audio are uploaded.
- Actual PCM matches rank before shared sample names. Unplayed favorites and
  unsupported formats can still match by catalogue names. This is not a global
  acoustic/AI similarity search.
- Bounded reads (20 MiB), up to 64 hashes per track, processing outside the audio
  thread, and persistent local history. Truncated files and silent samples are
  not indexed. AHX/HVL extensions are admitted by online catalogues and still
  validated by the native renderer.

- Year discovery can select Scene.org (archive event year) or Demozoo (release
  year), including list, random and continuous radio. Demozoo format filtering
  uses known file extensions; size filtering is hidden because sizes are unknown.
  A maximum-size filter elsewhere excludes unknown file sizes rather than
  treating them as zero bytes.

### Upstream 1.1.0 synchronization

- Integrated LossyDragon/DrakmodPlayer master at `fca874e`: refresh Media3
  duration after paused subsong changes; stop the engine when skipping past
  the last module; reduce idle frame polling to 10 Hz (50 Hz when observed).
- The upstream skip-key-release fix was already present. Version 1.1.0 /
  versionCode 24 follows upstream. Strict Kotlin lint and fork-specific
  signing, editor, catalogues, and renderer enhancements remain intact.
- ModArchive now has a device-encrypted user key and migrates the previous
  preference without deleting it unless encryption succeeds. Configure the
  key directly on Downloads or in Settings. Credentials are not committed to Git.
- Master CI does not cancel a release already being signed because a newer
  commit arrived; superseded pull request checks may still be cancelled.


### December radio startup and catalogue audit

- The year filter accepts all recognized tracker extensions when no format is selected.
  The Scene.org/Modland catalogue and online cache enforce a 20 MiB per-module
  safety limit even when no smaller maximum is selected. All supported extensions
  are now selectable via the additional format menu.
- Scene.org downloads use the archive's HTTPS endpoint directly. The public index
  was checked against the live gzip archive: 75 eligible event modules for 2026
  at test time. Results depend on the current archive and decoder compatibility.
- Radio reports catalogue loading, first download attempts and engine startup;
  it navigates only after the original radio item reaches the playing engine
  phase. Unresponsive downloads time out; the first track prefers a randomly
  ordered smaller candidate without dropping larger tracks from the station.
- Added CI NDK preinstallation with bounded retries for corrupt SDK downloads.
- Remaining validation: exercise both orientations, all station sources, audio
  focus and background playback on actual Android hardware. Future ideas:
  station persistence, queue controls, cross-catalogue artist discovery,
  channel mixer and lossless audio export.


### Player stability and discovery improvements

- Fixed the stale API-key preview reference that broke debug compilation.
- Spectrum: larger FFT and actual measured-bin interpolation for narrow low
  bands, plus a real waveform mode and frequency labels.
- Notifications: a stop-and-clear custom Media3 command with secondary-slot
  preference; Android controls which slots are exposed on each device.
- Samples: compact navigation seeds and positional result-list keys to prevent
  duplicate URL crashes. A device stack trace is still needed if another crash
  persists.
- Demozoo: exact API title search plus bounded prefix suggestions from the
  site's public JSON endpoint, hydrated via authenticated API requests at
  least 1.1 seconds apart. Added decade radio and optional competition podium
  filtering via Demozoo's official placing filter. Device-local custom keys override build keys.


### Extended playback tools

- Added a persisted player mixer view, with selected-channel waveform,
  instrument label, volume meters, mute and solo with previous mute restoration.
  Both OpenMPT and libxmp support volume; only OpenMPT supports live pan override.
  The mixer never edits the original module.
- Decoder comparison probes both backends independently and reports detected
  format/compatibility, rather than claiming that one renderer sounds better.
- Player WAV/FLAC exports use the independent OpenMPT render of the original
  module, up to ten minutes, without altering playback or applying live EQ/mix.
  FLAC encoder uses constant, fixed predictor/Rice and verbatim subframes and
  is verified by byte-for-byte FFmpeg PCM round-trip including partial frames.
- Sample matching now also indexes raw mono signed/unsigned IT and S3M samples;
  packed, stereo, synthesized and unsupported sample encodings are skipped.
- Added local genre radio and per-year local listening rankings.
- Further work requiring dedicated validation: true crossfade between independent
  audio streams, full native instrument/volume/effect command editing for every
  XM/IT variant, global genre/catalogue radio and comprehensive cross-catalogue rankings. Existing
  composer already provides MOD/XM/S3M/IT export and sample editing.

### Studio and discovery expansion

- Player mixer can render a ZIP of isolated stereo WAV channels using independent
  OpenMPT instances, with a 10-minute module limit and 512 MiB aggregate PCM
  budget. The live mix and EQ are intentionally not baked into these stems.
- Offline PCM analysis measures left/right peak, RMS and full-scale sample counts
  for the mix or selected solo channel; full-scale is a warning, not proof of clipping.
- Pattern inspector follows playback or loads another pattern without seeking.
  MOD/XM/S3M/IT basic order tables are read from the original header, otherwise a
  pattern list is shown. The event heat map identifies actual note/effect cells.
- Added a perspective, rolling FFT history to the spectrum view.
- Piano roll/step grid uses lazy time columns, sticky pitch labels and adjustable
  cell widths, keeping both editors on the same project model.
- Added per-project selective sample import from modules in the existing editable
  PCM subset, with compatible native bit depths/channel layouts only. Import
  preserves base PCM and loops, not the source XM instrument envelope or layers.
- Sample processing now provides fades, per-side DC removal and near-zero loop
  alignment without changing sample format or the original file.
- Mixed radio loads independent catalogue candidates with timeouts and permits
  artist, genre, format, size and year filters. Local recommendations rank known
  tracks by artist, format, genre and exact sample fingerprints.
- Listening recap records yearly online play starts from this update forward,
  without assigning old cumulative counts to an invented listening year.
- Pending: independent A/B decoder audio preview, crossfade, complete native
  XM/IT editing for all variants, broader offline catalogue index, persistent
  custom station presets, global genre/popularity data and device verification.


### December 23 stabilization batch

- Simplified Downloads into Search / Discover / Library with one catalogue selector,
  optional filter controls, and a single radio control.
- Radio candidate collection tolerates isolated catalogue errors and failed initial
  playback; filters apply to random selection too. Unknown metadata cannot satisfy
  a positive filter.
- Unified Android back transitions and removed overlapping tab compositions.
- Stable compact pattern geometry, stereo PCM visualizations, and live channel
  note dots (main voice per channel, not separately rendered NNA voices).
- Brazilian Portuguese resource coverage; English fallback on other locales.
- Integrated upstream fixes d79587e, 2ea635f and b0277e1, version 1.2.0 (25).
  Dependency upgrades and Android Auto power-mode changes remain deferred.
- Signed build receives both configured GitHub Actions secrets. A compiled APK
  cannot keep its embedded API credentials confidential; do not distribute
  personal-key builds publicly. No literal key is stored in Git.
- Runtime validation on physical devices, full XM/IT editing, and untested
  catalogue/decoder combinations remain separate tasks.

### Discovery and pattern follow-up

- Keep the active row centred at the start and end of every pattern. Fit and manual zoom use a uniform transform of the logical single-line grid. Absent secondary effects have no redundant placeholders.
- Search all catalogues, discover by decade, browse and tune into community/reviewer rankings, rated-track download/favorite counts, Demozoo podiums and recent releases, metadata-based recommendations of unheard candidates, unplayed favorites, and tracks not played for 30 days.
- Personal annual statistics count playback in the selected year, not the release year. Catalogue duplicates use matching hashes or download URLs. Download/favorite charts are a bounded rated-track sample, not global playback charts.
- Actual Android and authenticated API verification remain necessary.

### Player and discovery completion

- Local, read-only duplicate scan of indexed files up to 20 MiB (same-size candidates, SHA-256); online identity and full-file hashes, no title-only matching.
- Mod Archive genre IDs, monthly playback-start counts, artist follow/radio, unheard recommendations, finite result queues and smart library lists. Past plays cannot be assigned invented months.
- Online shared-sample search uses the Mod Archive instrument-name search, not audio fingerprints across the remote archive. Local sample matches can use indexed exact PCM fingerprints.
- Download/favorite rankings sample several published rating bands and use actual catalogue counters. Not a global hit chart; no fabricated cross-site score.
- Optional two-second overlap crossfade for the next loaded track, including early queue advancement near a known duration. Slow loading or audio-device changes can still cause gaps. No crossfade on repeat-one or before an upcoming subsong.
- Dedicated, bounded HivelyTracker AHX/HVL replay with pattern and channel data, plus a basic Doom MUS polyphonic synthesizer. MUS is an event score rather than a tracker; no fake patterns or soundfont bundled. Unknown .mus variants remain subject to the existing decoders. Hively seek replays effects but does not reconstruct the discarded waveform phase.
- Native synthetic fixtures, mutation coverage and JNI syntax checks; actual Android compilation and hardware/API validation remain necessary.

## Player and discovery expansion

- Player: current-track details using registered catalogue metadata, exact hashes from history, or local decoder metadata; shared samples, author timeline, and confirmed catalogue matches.
- Playback tools: sequence-specific A/B range with precise seek; persistent bookmarks per file and sequence. Range is cleared when loading another file or changing sequences.
- Visualizations: real FFT spectrogram history, actual pattern note-onset piano roll, and order-table song map (MOD/XM/S3M/IT, with jump positions captured as orders play).
- Discovery & library hub: Mod Archive lifetime-counter charts from sampled rated pages, technical filters with unknown fields excluded, followed-artist release feed and timeline, local sample/instrument header browser, annual catalogue listening recap with sharing.
- Versioned JSON backup of playlists, favorites, follows, listening records, bookmarks, presets, and selected interface/playback preferences. Music files, credentials, signing keys, folder grants, and device-specific audio settings are not included. Restore merges recorded counters without double-counting; inaccessible playlist entries are skipped.
- Scope: discovery rankings and timelines are bounded by actual API metadata and page availability; no download-count estimates or fuzzy identity claims.


### Playback/discovery polish and additions

- [x] Fit-to-width pattern text bitmap cache; cursor remains centered and compact notes retain colours.
- [x] Pitch map based on actual pattern notes, with live voice-volume gating and optional onset trails.
- [x] Connected responsive spectrum and discovery control groups; higher-resolution FFT history, dB heatmap and stereo display gain.
- [x] Demozoo charts for competition podiums and releases; catalogue date and paging fixes.
- [x] Original offline tracker-format artwork in Media3 metadata, mini player, playlists and module details.
- [x] Home-screen playback widget; parametric EQ with saved per-format profiles; bounded MIDI 0/1 import into IT.
- [ ] Verify Android rendering, gesture responsiveness, widget lifecycle, and signed release on real devices.
- [x] Keep the display awake while the full player visualizations are on screen.
- [x] Independent speed (0.5–2×) and pitch (±12 semitones) on libopenmpt; original-timeline seeking, bookmarks and loop anchors.
- [x] Demozoo release calendar by month (up to five API pages per request; exact month dates only).
- [x] Saved smart-list filters for indexed files with fresh preview and regular playlist snapshots.
- [x] Local custom covers for mini player, playlists and Media3 notifications/widget; private notes without editing module files.
- [x] Opt-in one-file sharing on private Wi-Fi, a random temporary URL, explicit stop, one download or five minutes, and automatic stop on leaving the dialog/app.
- [ ] Remaining longer-term ideas: artist graph, embedded format-safe metadata editor, persistent composer checkpoints, and extended editable formats.
- [ ] Android device and release build validation for the new additions; other decoder families do not yet support independent speed/pitch.

The MIDI import quantizes to sixteenths and uses built-in samples, rather than claiming General MIDI instrument fidelity.
The charts do not represent complete worldwide rankings.

### Final expansion and hardening

- [x] Compare local MOD/XM/S3M/IT modules by pattern statistics, pitch classes,
  row onsets, intervals, density, identical pattern slots and exact PCM samples.
  Similar-track suggestions compare up to 80 indexed local modules; this is not
  acoustic matching or a scan of the online catalogues.
- [x] Save a separately named copy with the embedded module title changed, using
  each format's fixed-width ASCII field; all other bytes are preserved.
- [x] Artist connections from explicit co-credits in known catalogue entries
  (not inferred links or complete demogroup membership).
- [x] Library backup includes custom cover PNGs, notes and smart playlist rules;
  credentials and music files remain excluded. Restore retains existing entries.
- [x] Eight persistent composer checkpoints, undoable restore, and piano/MIDI
  note-on recording quantized to tracker rows without overwriting occupied cells.
- [x] IT composer supports 64 channels; MOD supports 64, XM 32 and S3M 16 in the
  PCM composer subset. Native pattern-only editing retains opaque XM/S3M/IT data.
- [x] Playback focus attenuates other channels while preserving their gain settings.
- [x] libxmp relative playback speed using the original scanned timeline.
  Independent pitch remains exclusive to libopenmpt.
- [x] Presentation mode, perspective 3D note-onset view, and opt-in local Wi-Fi
  audio streaming of up to six user-selected modules as WAV with HTTP seeking.
- [x] Synthetic unit regression coverage for quantization, 64-channel IT, title
  preservation, similarity and HTTP byte-range validation.
- [ ] Full Android compilation/runtime verification, physical-device checks at
  32/64 channels, native instrument/sample editors outside the supported PCM
  subset, catalogue-wide similarity, and independent pitch on other decoders.
