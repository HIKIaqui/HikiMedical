# Hiki Medical 0.1.1

Projeto Gradle para Minecraft 1.21.1, NeoForge 21.1.218 e Java 21.

## Abrir no IntelliJ IDEA

1. Extraia o ZIP e abra a pasta `Hiki-Medical` como projeto Gradle.
2. Em **Settings → Build, Execution, Deployment → Build Tools → Gradle**, selecione um JDK 21 como **Gradle JVM** e use o Gradle Wrapper do projeto.
3. Aguarde a sincronização. Para compilar, rode `.\gradlew.bat build` no terminal do IntelliJ.
4. Pra iniciar o jogo pelo projeto, copie para `libs/` o Create Big Pharma e as dependências dele da instância Prism (Create, Ponder e demais dependências dessa versão). Rode a tarefa Gradle `runClient`. A pasta pode ficar vazia se você só quiser compilar.

O jogo exige Create Big Pharma. Os JARs colocados em `libs/` entram no ambiente de desenvolvimento e são distribuídos separadamente do mod.

## Ferida e sangramento

Um golpe com dano final de pelo menos 2 pontos e uma entidade de origem pode abrir uma ferida. Com os valores padrão, a chance de ferida é 65%, seguida de uma chance de sangramento de 65%. Ataques diretos e projéteis entram nas rolagens. Ferida aberta dura 5 minutos e sangramento dura 2. O sangramento termina mais cedo se a ferida fechar.

Sangramento I, II e III começa, respectivamente, em 2, 6 e 12 pontos de dano efetivo. O dano efetivo é o dano aplicado à vida. Cada nível drena sangue por segundo. Perder sangue reduz a vida máxima. Com a barra de comida acima de 16 pontos, o sangue se recupera aos poucos. Ao chegar a zero, o jogador morre com a regra padrão.

`config/hiki_medical/injuries.json` é gerado no primeiro boot. Os tempos usam ticks e as chances usam valores entre 0 e 1. Em `bleed_excess_damage_thresholds`, os dois números são somados ao dano mínimo pra determinar os níveis II e III. Reinicie depois de alterar os valores. Se o JSON estiver inválido, o log identifica o arquivo e o jogo usa os valores padrão.

## Testar

Em sobrevivência com permissão de operador:

| Comando | Resultado |
|---|---|
| `/hmedical apply open_wound 10` | Abre uma ferida por pelo menos 10 segundos. |
| `/hmedical apply bleeding 10 3` | Abre uma ferida com sangramento III por pelo menos 10 segundos. |
| `/hmedical status` | Mostra sangue, duração da ferida e estágio do sangramento. |
| `/hmedical reset` | Limpa os ferimentos desta versão e restaura o sangue. |

## Testar em uma cópia do Apocalypse

Esta versão cobre ferida aberta, sangramento e perda de sangue. Use uma **cópia da instância e do save** para comparar o comportamento.

Antes de abrir a cópia com o mod:

1. Desative `kubejs/server_scripts/10_hiki_medical.js` na cópia.
2. Desative `kubejs/server_scripts/hiki_antiseptic_use_gate.js` na cópia. Bandagens, antisséptico e transfusões devem esperar a integração com o LesRaisins. Pra evitar gastar cargas sem tratamento no teste, retire da configuração de consumíveis as entradas de bandagem, antisséptico e bolsas.

Os efeitos do mod são `hiki_medical:open_wound` e `hiki_medical:bleeding`. O arquivo `hiki_registry.js` pode manter seus registros originais. O mod reaproveita os campos de ferida, sangramento e sangue no NBT `hiki_medical` e atualiza os efeitos e o modificador de vida ao carregar o jogador. A lógica de infecção, tratamentos e integrações com LesRaisins e Parcool está prevista para etapas posteriores.
