# Início Limpo

**Launcher minimalista e sem anúncios para Android TV**, feito para o Xiaomi Mi Box S (Android 9),
mas compatível com qualquer Android TV 5.0+.

A tela inicial do Google TV/Android TV passou a exibir banners patrocinados, fileiras de
"recomendações" e vitrines de lojas que não podem ser desligadas. O Início Limpo substitui essa tela
por uma grade simples com os apps instalados, e nada além disso.

- 🚫 **Sem permissão de internet**: não baixa anúncios, recomendações nem envia dados
- 🪶 **Leve**: ~30–40 MB de RAM (o launcher do Google usa ~70–130 MB)
- 🎮 **Feito para o controle remoto**: navegação por setas, foco destacado com borda externa
- 🗂️ Reordenar e ocultar apps, com tudo salvo no aparelho
- 🔄 Apps instalados ou removidos aparecem e somem sozinhos
- 🧩 Um único arquivo Java, sem dependências, compilado **sem Gradle**

## Uso com o controle

| Ação | Botão |
|---|---|
| Abrir app | **OK** |
| Opções do app (mover, ocultar, informações) | **segurar OK** (ou botão Menu) |
| Reexibir apps ocultos | botão **"Apps ocultos"** no topo (só aparece se houver algum) |
| Configurações da TV | botão **"Configurações"** no topo |
| Voltar ao primeiro app | **Home** estando na tela inicial |

## Estrutura

```
AndroidManifest.xml                         declaração do app (HOME + LEANBACK_LAUNCHER, sem permissões)
src/com/local/tvlauncher/MainActivity.java  todo o código do launcher
res/                                        banner, ícone, tema e textos
build.ps1                                   script de compilação (Windows/PowerShell)
```

## Compilar

Requisitos (Windows):

- JDK 17, por exemplo: `winget install Microsoft.OpenJDK.17`
- Android SDK command-line tools, com `platforms/android-28` e `build-tools/34.0.0`
  (padrão em `%LOCALAPPDATA%\Android\Sdk`, ou defina `ANDROID_HOME`)
- `adb` (Android Platform Tools), por exemplo: `winget install Google.PlatformTools`

```powershell
powershell -ExecutionPolicy Bypass -File build.ps1
```

Gera `MiBoxLauncher.apk`. Na primeira compilação, o script cria uma chave de assinatura local
(`assinatura.keystore`). **Guarde-a**: atualizações do app instalado precisam ser assinadas com a mesma
chave. Ela fica fora do Git (`.gitignore`).

## Instalar e ativar

1. Na TV: **Configurações → Preferências do dispositivo → Sobre**, clique 7× em **Build**. Depois, em
   **Opções do desenvolvedor**, ative **Depuração USB** (no Mi Box S isso já libera o ADB pela rede).
2. No PC, troque `IP_DA_TV` pelo IP do aparelho:

```powershell
adb connect IP_DA_TV:5555
adb install -r MiBoxLauncher.apk
```

Nesse ponto, o Início Limpo já aparece na lista de apps da TV e pode ser testado sem trocar nada.

3. Para torná-lo a tela inicial, desative o launcher do Google. Ele é **desativado, não desinstalado**:

```powershell
adb shell pm disable-user --user 0 com.google.android.tvlauncher
```

### Desfazer (voltar ao launcher do Google)

```powershell
adb shell pm enable com.google.android.tvlauncher
adb uninstall com.local.tvlauncher
```

Se quiser manter o Início Limpo instalado, pule a segunda linha. Se a TV perguntar qual tela inicial
usar, escolha a do Google.

## Personalizar

- **Cor da borda de seleção**: constante `FOCUS_COLOR` em `MainActivity.java` (padrão âmbar `0xFFFFB300`)
- **Fundo**: gradiente em `buildRoot()`
- **Tamanho dos cards**: cálculo de colunas em `rebuildGrid()` (~180 dp por card)

## Observações

- Testado em um Xiaomi Mi Box S (MIBOX4, Android 9, 1080p).
- Não inclui as fileiras de "Assistir em seguida" nem os canais dos apps, de propósito.
- O botão de microfone/Assistente não é tratado pelo launcher.

## Licença

Distribuído sob a [licença MIT](LICENSE): use, copie, modifique e distribua à vontade, mantendo o aviso
de copyright.

Este projeto não tem relação com Google ou Xiaomi. Android TV e Google TV são marcas do Google LLC.
